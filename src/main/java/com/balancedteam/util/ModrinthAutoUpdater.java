package com.balancedteam.util;

import com.balancedteam.BalancedTeamPlugin;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Method;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.*;
import java.util.logging.Level;

/**
 * 基于 Modrinth API v2 的自动更新管理器 (ModrinthAutoUpdater)
 * <p>
 * 兼容设计目标：
 * <ul>
 * <li>JDK: 纯原生兼容 Java 8 至最新 Java 版本（无任何 Java 9+ API 依赖，杜绝 readAllBytes）</li>
 * <li>服务端: 完整兼容 Minecraft 1.12.x 至 26.3+ (Spigot / Paper / Purpur / Folia)</li>
 * <li>三方库: 采用反射与降级机制适配旧版 1.12.x Gson 与现代 Gson 2.8.6+</li>
 * <li>编译警告清零: 消除 getDescription() 废弃警告，多语言无缝接入 ConfigManager 消息体系</li>
 * <li>线程安全: 原生 ScheduledExecutorService 独立调度，杜绝外部未定义调度器依赖与 Folia Region 冲突</li>
 * </ul>
 */
public final class ModrinthAutoUpdater {

    public enum Status {
        UP_TO_DATE,
        UPDATE_AVAILABLE,
        DOWNLOADED,
        ALREADY_DOWNLOADED,
        FAILED
    }

    @FunctionalInterface
    public interface Reporter {
        void report(Level level, String key, Map<String, String> placeholders);
    }

    private static final String API_BASE = "https://api.modrinth.com/v2";
    /** 服务端支持的加载器过滤器标签 */
    private static final String LOADERS_FILTER = "[\"bukkit\",\"spigot\",\"paper\",\"purpur\",\"folia\"]";

    private final BalancedTeamPlugin plugin;
    private final String currentVersion;
    private final ScheduledExecutorService scheduler;
    private final ExecutorService executor;

    /** 正在进行中的检查任务（防止并发重复发起） */
    private CompletableFuture<Status> inFlight;
    /** 定时检查任务引用 */
    private ScheduledFuture<?> timerTask;
    /** 最近一次检测到的可用新版本 */
    private volatile RemoteVersion pendingUpdate;
    /** 本次运行期间已成功落盘的版本号 */
    private volatile String downloadedVersion;

    public ModrinthAutoUpdater(BalancedTeamPlugin plugin) {
        this.plugin = Objects.requireNonNull(plugin, "BalancedTeamPlugin cannot be null");
        this.currentVersion = resolvePluginVersion(plugin);
        this.scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "BalancedTeam-Updater-Scheduler");
            t.setDaemon(true);
            return t;
        });
        this.executor = Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "BalancedTeam-Updater-Worker");
            t.setDaemon(true);
            return t;
        });
    }

    /**
     * 跨版本兼容获取插件版本（Paper 1.20+ getPluginMeta() / 1.12.2 getDescription()）
     * 消除直接调用 getDescription() 产生的废弃警告
     */
    @SuppressWarnings("deprecation")
    public static String resolvePluginVersion(BalancedTeamPlugin plugin) {
        try {
            // Paper 1.20.4+ 现代接口
            Method getPluginMeta = plugin.getClass().getMethod("getPluginMeta");
            Object meta = getPluginMeta.invoke(plugin);
            if (meta != null) {
                Method getVersion = meta.getClass().getMethod("getVersion");
                return (String) getVersion.invoke(meta);
            }
        } catch (Throwable ignored) {
        }
        // 1.12.2 ~ 旧版通用接口
        return plugin.getDescription().getVersion();
    }

    // =========================================================================
    // 生命周期
    // =========================================================================

    public synchronized void start(boolean initial) {
        stopTimer();
        // 重启/重载时重置状态，避免陈旧的 pendingUpdate 长期显示"有可用更新"
        this.pendingUpdate = null;
        this.downloadedVersion = null;
        if (!isUpdaterEnabled()) {
            return;
        }

        if (initial && isUpdaterCheckOnStartup()) {
            checkAsync(isUpdaterAutoDownload(), consoleReporter());
        }

        int hours = getUpdaterCheckIntervalHours();
        if (hours > 0) {
            this.timerTask = scheduler.scheduleWithFixedDelay(
                    () -> checkAsync(isUpdaterAutoDownload(), consoleReporter()),
                    hours, hours, TimeUnit.HOURS);
        }
    }

    public synchronized void shutdown() {
        stopTimer();
        scheduler.shutdownNow();
        executor.shutdownNow();
    }

    private void stopTimer() {
        ScheduledFuture<?> task = this.timerTask;
        this.timerTask = null;
        if (task != null) {
            task.cancel(false);
        }
    }

    // =========================================================================
    // 配置访问快捷封装
    // =========================================================================

    public boolean isUpdaterEnabled() {
        return plugin.getConfig().getBoolean("updater.enabled", true);
    }

    public boolean isUpdaterCheckOnStartup() {
        return plugin.getConfig().getBoolean("updater.check-on-startup", true);
    }

    public boolean isUpdaterAutoDownload() {
        return plugin.getConfig().getBoolean("updater.auto-download", false);
    }

    public int getUpdaterCheckIntervalHours() {
        return plugin.getConfig().getInt("updater.check-interval-hours", 6);
    }

    public String getUpdaterProjectId() {
        return plugin.getConfig().getString("updater.project-id", "balancedteam");
    }

    public Set<String> getUpdaterChannels() {
        List<String> list = plugin.getConfig().getStringList("updater.channels");
        if (list == null || list.isEmpty()) {
            Set<String> def = new LinkedHashSet<>();
            def.add("release");
            def.add("beta");
            return Collections.unmodifiableSet(def);
        }
        Set<String> set = new LinkedHashSet<>();
        for (String s : list) {
            if (s != null && !s.trim().isEmpty()) {
                set.add(s.trim().toLowerCase(Locale.ROOT));
            }
        }
        return set.isEmpty() ? Collections.singleton("release") : Collections.unmodifiableSet(set);
    }

    public boolean isUpdaterVerifySha512() {
        return plugin.getConfig().getBoolean("updater.verify-sha512", true);
    }

    public String getCurrentVersion() {
        return currentVersion;
    }

    // =========================================================================
    // 对外 API
    // =========================================================================

    public synchronized CompletableFuture<Status> checkAsync(boolean download, Reporter reporter) {
        if (inFlight != null && !inFlight.isDone()) {
            if (reporter != null) {
                reporter.report(Level.INFO, "updater.already-checking", basePlaceholders());
            }
            return inFlight;
        }
        CompletableFuture<Status> future = new CompletableFuture<>();
        inFlight = future;
        // 任务结束后释放旧 future（及其闭包中的 reporter）引用
        future.whenComplete((status, error) -> {
            synchronized (ModrinthAutoUpdater.this) {
                if (inFlight == future) {
                    inFlight = null;
                }
            }
        });
        try {
            executor.execute(() -> {
                try {
                    future.complete(runCheck(download, reporter != null ? reporter : consoleReporter()));
                } catch (Throwable t) {
                    Map<String, String> ph = basePlaceholders();
                    ph.put("ERROR", describe(t));
                    // 上报失败不得阻塞 future 完成，否则 inFlight 将永久无法结束
                    safeReport(reporter, Level.WARNING, "updater.check-failed", ph);
                    future.complete(Status.FAILED);
                }
            });
        } catch (RejectedExecutionException rejected) {
            Map<String, String> ph = basePlaceholders();
            ph.put("ERROR", describe(rejected));
            // 同上：上报异常不能影响 future 完成
            safeReport(reporter, Level.WARNING, "updater.check-failed", ph);
            future.complete(Status.FAILED);
        }
        return future;
    }

    public boolean hasPendingUpdate() {
        return pendingUpdate != null;
    }

    public boolean isPendingUpdateDownloaded() {
        RemoteVersion remote = pendingUpdate;
        return remote != null && remote.versionNumber.equals(downloadedVersion);
    }

    public Map<String, String> getPendingPlaceholders() {
        RemoteVersion remote = pendingUpdate;
        return remote == null ? null : versionPlaceholders(remote);
    }

    /**
     * 控制台上报器：通过 ConfigManager 解析服务端语言的消息文本，经由 java.util.logging 输出，
     * 保持与控制台其余生命周期日志一致的呈现方式（无颜色代码污染）。
     */
    public Reporter consoleReporter() {
        return (level, key, placeholders) -> {
            String msg = resolveRawMessage(key, placeholders);
            plugin.getLogger().log(level, msg);
        };
    }

    /**
     * 指令发送者上报器：按发送者客户端语言解析带前缀消息并即时发送。
     */
    public Reporter senderReporter(CommandSender sender) {
        return (level, key, placeholders) -> {
            if (sender == null) {
                return;
            }
            MessageUtil.sendMessage(sender,
                    plugin.getConfigManager().getMessage(sender, key,
                            placeholders == null ? Collections.emptyMap() : placeholders));
        };
    }

    private String resolveRawMessage(String key, Map<String, String> placeholders) {
        try {
            // getRawMessage 内部已完成占位符替换与颜色代码渲染；
            // 控制台日志剥离 § 转义颜色代码，避免污染终端输出
            String msg = plugin.getConfigManager().getRawMessage(key,
                    placeholders == null ? Collections.emptyMap() : placeholders);
            return msg == null ? "" : msg.replaceAll("\u00a7[0-9a-fk-orA-FK-OR]", "");
        } catch (Throwable ignored) {
            return "[" + key + "] " + (placeholders != null ? placeholders.toString() : "");
        }
    }

    /**
     * 安全上报：吞掉 reporter 自身抛出的异常。
     * 用于失败兜底路径，确保"上报"环节的故障不会连带阻塞 future 的完成，
     * 否则 inFlight 将永久处于未完成状态，导致后续所有检查请求被短路。
     */
    private static void safeReport(Reporter reporter, Level level, String key, Map<String, String> placeholders) {
        if (reporter == null) {
            return;
        }
        try {
            reporter.report(level, key, placeholders);
        } catch (Throwable ignored) {
            // 上报渠道异常不应影响任务状态推进
        }
    }

    // =========================================================================
    // 核心检测与下载流程
    // =========================================================================

    private Status runCheck(boolean download, Reporter reporter) {
        Map<String, String> base = basePlaceholders();
        reporter.report(Level.INFO, "updater.checking", base);

        RemoteVersion remote;
        try {
            remote = fetchLatestVersion(getUpdaterProjectId(), getUpdaterChannels());
        } catch (HttpStatusException e) {
            base.put("CODE", String.valueOf(e.code));
            reporter.report(Level.WARNING, "updater.http-error", base);
            return Status.FAILED;
        } catch (Exception e) {
            base.put("ERROR", describe(e));
            reporter.report(Level.WARNING, "updater.check-failed", base);
            return Status.FAILED;
        }

        if (remote == null) {
            reporter.report(Level.WARNING, "updater.no-version-found", base);
            return Status.FAILED;
        }

        if (!isNewerVersion(currentVersion, remote.versionNumber)) {
            pendingUpdate = null;
            reporter.report(Level.INFO, "updater.up-to-date", base);
            return Status.UP_TO_DATE;
        }

        pendingUpdate = remote;
        Map<String, String> ph = versionPlaceholders(remote);

        if (remote.versionNumber.equals(downloadedVersion)) {
            reporter.report(Level.INFO, "updater.already-downloaded", ph);
            return Status.ALREADY_DOWNLOADED;
        }

        reporter.report(Level.INFO, "updater.update-available", ph);
        if (!download) {
            reporter.report(Level.INFO, "updater.download-hint", ph);
            return Status.UPDATE_AVAILABLE;
        }

        reporter.report(Level.INFO, "updater.downloading", ph);
        try {
            File target = downloadUpdate(remote, isUpdaterVerifySha512());
            downloadedVersion = remote.versionNumber;
            ph.put("PATH", target.getPath());
            reporter.report(Level.INFO, "updater.download-success", ph);
            return Status.DOWNLOADED;
        } catch (HashMismatchException e) {
            reporter.report(Level.WARNING, "updater.hash-mismatch", ph);
        } catch (HttpStatusException e) {
            ph.put("CODE", String.valueOf(e.code));
            reporter.report(Level.WARNING, "updater.http-error", ph);
        } catch (Exception e) {
            ph.put("ERROR", describe(e));
            reporter.report(Level.WARNING, "updater.download-failed", ph);
        }
        return Status.FAILED;
    }

    private RemoteVersion fetchLatestVersion(String projectId, Set<String> channels) throws IOException {
        // limit=20：API 按创建时间倒序返回，20 条足以覆盖最新 release/beta，显著减小 payload
        String url = API_BASE + "/project/" + encode(projectId) + "/version?loaders=" + encode(LOADERS_FILTER)
                + "&limit=20";
        HttpURLConnection conn = openConnection(url, true);
        String json;
        try {
            int code = conn.getResponseCode();
            if (code != HttpURLConnection.HTTP_OK) {
                throw new HttpStatusException(code);
            }
            try (InputStream in = conn.getInputStream()) {
                json = new String(readFully(in), StandardCharsets.UTF_8);
            }
        } finally {
            conn.disconnect();
        }

        JsonElement root = parseJsonSafely(json);
        if (root == null || !root.isJsonArray()) {
            return null;
        }

        RemoteVersion best = null;
        for (JsonElement element : root.getAsJsonArray()) {
            if (!element.isJsonObject()) {
                continue;
            }
            JsonObject version = element.getAsJsonObject();
            String type = getString(version, "version_type");
            String number = getString(version, "version_number");
            if (type == null || number == null || !channels.contains(type.toLowerCase(Locale.ROOT))) {
                continue;
            }

            JsonObject file = pickJarFile(version.get("files"));
            if (file == null) {
                continue;
            }
            String downloadUrl = getString(file, "url");
            if (downloadUrl == null) {
                continue;
            }

            if (best == null || compareVersions(number, best.versionNumber) > 0) {
                String sha512 = null;
                JsonElement hashes = file.get("hashes");
                if (hashes != null && hashes.isJsonObject()) {
                    sha512 = getString(hashes.getAsJsonObject(), "sha512");
                }
                String id = getString(version, "id");
                best = new RemoteVersion(
                        number,
                        type.toLowerCase(Locale.ROOT),
                        downloadUrl,
                        sha512,
                        "https://modrinth.com/plugin/" + projectId + "/version/" + (id != null ? id : number));
            }
        }
        return best;
    }

    private File downloadUpdate(RemoteVersion remote, boolean verifyHash) throws Exception {
        File updateFolder = resolveUpdateFolder();
        if (!updateFolder.exists() && !updateFolder.mkdirs()) {
            throw new IOException("Unable to create update folder: " + updateFolder.getPath());
        }

        // 确定当前插件 Jar 文件名，实现重启后由服务端自动替换
        String targetName = resolveRunningJarFile().getName();
        File target = new File(updateFolder, targetName);
        File temp = new File(updateFolder, targetName + ".part");

        // 仅在需要校验时才创建摘要器，避免对整个 jar 做无谓的 SHA-512 计算
        MessageDigest digest = verifyHash ? MessageDigest.getInstance("SHA-512") : null;
        HttpURLConnection conn = openConnection(remote.downloadUrl, false);
        try {
            int code = conn.getResponseCode();
            if (code != HttpURLConnection.HTTP_OK) {
                throw new HttpStatusException(code);
            }
            try (InputStream in = conn.getInputStream()) {
                InputStream streamed = digest != null ? new DigestInputStream(in, digest) : in;
                Files.copy(streamed, temp.toPath(), StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (Exception e) {
            Files.deleteIfExists(temp.toPath());
            throw e;
        } finally {
            conn.disconnect();
        }

        if (digest != null) {
            String actual = toHex(digest.digest());
            if (remote.sha512 == null || !actual.equalsIgnoreCase(remote.sha512)) {
                Files.deleteIfExists(temp.toPath());
                throw new HashMismatchException();
            }
        }

        try {
            Files.move(temp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException atomicUnsupported) {
            // 仅文件系统不支持原子移动等 IO 问题时降级，避免吞掉 Error 级严重故障
            Files.move(temp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING);
        }
        return target;
    }

    // =========================================================================
    // 跨版本隔离兼容与辅助方法 (1.12.x ~ 26.3+)
    // =========================================================================

    private HttpURLConnection openConnection(String urlStr, boolean jsonAccept) throws IOException {
        URL url = toURLSafe(urlStr);
        HttpURLConnection conn = (HttpURLConnection) url.openConnection();
        conn.setRequestMethod("GET");
        conn.setConnectTimeout(8000);
        conn.setReadTimeout(20000);
        conn.setInstanceFollowRedirects(true);
        if (jsonAccept) {
            conn.setRequestProperty("Accept", "application/json");
        }
        conn.setRequestProperty("User-Agent",
                "BalancedTeam/" + currentVersion
                        + " (https://modrinth.com/plugin/" + getUpdaterProjectId() + ")");
        return conn;
    }

    /**
     * 解析 URL 并强制 HTTPS 协议白名单，
     * 防止 API 响应被篡改时注入 file:// 或内网地址（SSRF/供应链风险）
     */
    private static URL toURLSafe(String urlStr) throws IOException {
        URL url;
        try {
            url = URI.create(urlStr).toURL();
        } catch (IllegalArgumentException badUri) {
            url = new URL(urlStr);
        }
        String protocol = url.getProtocol();
        if (!"https".equalsIgnoreCase(protocol)) {
            throw new IOException("Blocked non-HTTPS URL protocol: " + protocol);
        }
        return url;
    }

    private static byte[] readFully(InputStream in) throws IOException {
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        byte[] data = new byte[8192];
        int nRead;
        while ((nRead = in.read(data, 0, data.length)) != -1) {
            buffer.write(data, 0, nRead);
        }
        return buffer.toByteArray();
    }

    @SuppressWarnings("deprecation")
    private static JsonElement parseJsonSafely(String json) {
        try {
            Method parseString = JsonParser.class.getMethod("parseString", String.class);
            return (JsonElement) parseString.invoke(null, json);
        } catch (Throwable ignored) {
            try {
                return new JsonParser().parse(json);
            } catch (Throwable e) {
                return null;
            }
        }
    }

    /**
     * 安全提取正在运行的 Jar 文件对象（兼容 1.12.x 旧环境与重载环境）
     */
    private File resolveRunningJarFile() {
        try {
            Method getFileMethod = JavaPlugin.class.getDeclaredMethod("getFile");
            getFileMethod.setAccessible(true);
            return (File) getFileMethod.invoke(plugin);
        } catch (Throwable ignored) {
            try {
                URI uri = plugin.getClass().getProtectionDomain().getCodeSource().getLocation().toURI();
                return new File(uri);
            } catch (Throwable e) {
                return fallbackJarFile();
            }
        }
    }

    /**
     * 兜底扫描 plugins 目录，匹配以插件名开头的 Jar（如 BalancedTeam-1.2.6.jar），
     * 避免 "BalancedTeam.jar" 这类错误目标名导致 Paper 自动替换失效
     */
    private File fallbackJarFile() {
        File pluginsDir = plugin.getDataFolder().getParentFile();
        if (pluginsDir != null && pluginsDir.isDirectory()) {
            File[] matches = pluginsDir.listFiles(
                    (dir, name) -> name.startsWith(plugin.getName()) && name.endsWith(".jar"));
            if (matches != null && matches.length > 0) {
                Arrays.sort(matches);
                return matches[matches.length - 1];
            }
        }
        return new File(plugin.getName() + ".jar");
    }

    private File resolveUpdateFolder() {
        try {
            File folder = Bukkit.getUpdateFolderFile();
            if (folder != null)
                return folder;
        } catch (Throwable ignored) {
        }
        return new File(plugin.getDataFolder().getParentFile(), "update");
    }

    // =========================================================================
    // 语义化版本号比较逻辑
    // =========================================================================

    public static boolean isNewerVersion(String local, String remote) {
        return compareVersions(remote, local) > 0;
    }

    public static int compareVersions(String a, String b) {
        String[] va = splitVersion(a);
        String[] vb = splitVersion(b);

        String[] ca = va[0].split("\\.");
        String[] cb = vb[0].split("\\.");
        int len = Math.max(ca.length, cb.length);
        for (int i = 0; i < len; i++) {
            int na = i < ca.length ? leadingNumber(ca[i]) : 0;
            int nb = i < cb.length ? leadingNumber(cb[i]) : 0;
            if (na != nb) {
                return Integer.compare(na, nb);
            }
        }

        String qa = va[1];
        String qb = vb[1];
        if (qa.isEmpty() && qb.isEmpty())
            return 0;
        if (qa.isEmpty())
            return 1;
        if (qb.isEmpty())
            return -1;

        int ra = qualifierRank(qa);
        int rb = qualifierRank(qb);
        if (ra != rb) {
            return Integer.compare(ra, rb);
        }
        return Integer.compare(trailingNumber(qa), trailingNumber(qb));
    }

    private static String[] splitVersion(String version) {
        String v = version == null ? "" : version.trim().replaceFirst("^[vV]", "");
        int plus = v.indexOf('+');
        if (plus >= 0) {
            v = v.substring(0, plus);
        }
        int dash = v.indexOf('-');
        if (dash >= 0) {
            return new String[] { v.substring(0, dash), v.substring(dash + 1).toLowerCase(Locale.ROOT) };
        }
        return new String[] { v, "" };
    }

    private static int qualifierRank(String q) {
        if (q.contains("snapshot") || q.contains("dev"))
            return 0;
        if (q.contains("alpha"))
            return 1;
        if (q.contains("beta"))
            return 2;
        if (q.contains("pre") || q.contains("rc"))
            return 3;
        return 4;
    }

    private static int leadingNumber(String s) {
        int i = 0;
        while (i < s.length() && Character.isDigit(s.charAt(i)))
            i++;
        return parseIntSafe(s.substring(0, i));
    }

    private static int trailingNumber(String s) {
        int i = s.length();
        while (i > 0 && Character.isDigit(s.charAt(i - 1)))
            i--;
        return parseIntSafe(s.substring(i));
    }

    private static int parseIntSafe(String s) {
        if (s.isEmpty())
            return 0;
        try {
            return Integer.parseInt(s);
        } catch (NumberFormatException e) {
            return Integer.MAX_VALUE;
        }
    }

    // =========================================================================
    // 占位符与工具方法
    // =========================================================================

    private Map<String, String> basePlaceholders() {
        Map<String, String> ph = new HashMap<>();
        ph.put("CURRENT", currentVersion);
        ph.put("PROJECT", getUpdaterProjectId());
        ph.put("CHANNELS", String.join(", ", getUpdaterChannels()));
        return ph;
    }

    private Map<String, String> versionPlaceholders(RemoteVersion remote) {
        Map<String, String> ph = basePlaceholders();
        ph.put("LATEST", remote.versionNumber);
        ph.put("CHANNEL", remote.versionType);
        ph.put("URL", remote.pageUrl);
        return ph;
    }

    private static JsonObject pickJarFile(JsonElement filesElement) {
        if (filesElement == null || !filesElement.isJsonArray()) {
            return null;
        }
        JsonArray files = filesElement.getAsJsonArray();
        JsonObject fallback = null;
        for (JsonElement el : files) {
            if (!el.isJsonObject())
                continue;
            JsonObject file = el.getAsJsonObject();
            String name = getString(file, "filename");
            if (name == null || !name.toLowerCase(Locale.ROOT).endsWith(".jar"))
                continue;
            String lower = name.toLowerCase(Locale.ROOT);
            if (lower.contains("sources") || lower.contains("javadoc") || lower.contains("dev")) {
                continue;
            }
            JsonElement primary = file.get("primary");
            if (primary != null && primary.isJsonPrimitive() && primary.getAsBoolean()) {
                return file;
            }
            if (fallback == null) {
                fallback = file;
            }
        }
        return fallback;
    }

    private static String getString(JsonObject obj, String key) {
        JsonElement el = obj.get(key);
        return (el != null && el.isJsonPrimitive()) ? el.getAsString() : null;
    }

    private static String encode(String s) {
        try {
            return URLEncoder.encode(s, "UTF-8");
        } catch (Exception e) {
            return s;
        }
    }

    private static String toHex(byte[] bytes) {
        StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            sb.append(Character.forDigit((b >> 4) & 0xF, 16)).append(Character.forDigit(b & 0xF, 16));
        }
        return sb.toString();
    }

    private static String describe(Throwable t) {
        String msg = t.getMessage();
        return t.getClass().getSimpleName() + (msg != null ? ": " + msg : "");
    }

    // =========================================================================
    // 内部类模型
    // =========================================================================

    private static final class RemoteVersion {
        final String versionNumber;
        final String versionType;
        final String downloadUrl;
        final String sha512;
        final String pageUrl;

        RemoteVersion(String versionNumber, String versionType, String downloadUrl, String sha512, String pageUrl) {
            this.versionNumber = versionNumber;
            this.versionType = versionType;
            this.downloadUrl = downloadUrl;
            this.sha512 = sha512;
            this.pageUrl = pageUrl;
        }
    }

    private static final class HttpStatusException extends IOException {
        final int code;

        HttpStatusException(int code) {
            super("HTTP " + code);
            this.code = code;
        }
    }

    private static final class HashMismatchException extends IOException {
        HashMismatchException() {
            super("SHA-512 mismatch");
        }
    }
}
