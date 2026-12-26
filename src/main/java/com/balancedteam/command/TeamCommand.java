package com.balancedteam.command;

import com.balancedteam.BalancedTeamPlugin;
import com.balancedteam.gui.ConfirmGui;
import com.balancedteam.gui.MemberManageGui;
import com.balancedteam.gui.TeamListGui;
import com.balancedteam.gui.TeamMenuGui;
import com.balancedteam.gui.TeamNotJoinedGui;
import com.balancedteam.gui.TeamSelectGui;
import com.balancedteam.model.Team;
import com.balancedteam.model.TeamMember;
import com.balancedteam.model.TeamRole;
import com.balancedteam.util.MessageUtil;
import com.balancedteam.util.PermissionUtil;
import com.balancedteam.util.SoundUtil;
import com.balancedteam.util.TimeUtil;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;

import java.util.*;
import java.util.stream.Collectors;

/**
 * 玩家团队主指令处理器 (/team, /t)
 */
public class TeamCommand implements CommandExecutor, TabCompleter {

    private final BalancedTeamPlugin plugin;

    public TeamCommand(BalancedTeamPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length == 0) {
            if (sender instanceof Player) {
                Player player = (Player) sender;
                Team team = plugin.getTeamManager().getTeamByPlayer(player.getUniqueId());
                if (team != null) {
                    TeamMenuGui.open(plugin, player);
                } else {
                    TeamNotJoinedGui.open(plugin, player);
                }
            } else {
                sendHelp(sender);
            }
            return true;
        }

        String sub = args[0].toLowerCase();
        switch (sub) {
            case "help":
                sendHelp(sender);
                break;
            case "list":
                int page = 1;
                if (args.length > 1) {
                    try {
                        page = Integer.parseInt(args[1]);
                    } catch (NumberFormatException ignored) {
                    }
                }
                if (sender instanceof Player) {
                    TeamListGui.open(plugin, (Player) sender, page);
                } else {
                    sendConsoleTeamList(sender, page);
                }
                break;
            case "info":
                handleInfo(sender, args);
                break;
            case "lang":
            case "language": {
                String[] langArgs = args.length > 1 ? Arrays.copyOfRange(args, 1, args.length) : new String[0];
                TeamLangCommand.handleLangCommand(plugin, sender, langArgs);
                break;
            }
            // 以下为必须由玩家在游戏内执行的指令
            case "menu":
            case "gui": {
                if (!(sender instanceof Player)) {
                    MessageUtil.sendMessage(sender, plugin.getConfigManager().getMessage(sender, "player_only"));
                    return true;
                }
                Player player = (Player) sender;
                Team team = plugin.getTeamManager().getTeamByPlayer(player.getUniqueId());
                if (team != null) {
                    TeamMenuGui.open(plugin, player);
                } else {
                    TeamNotJoinedGui.open(plugin, player);
                }
                break;
            }
            case "members":
            case "member": {
                if (!(sender instanceof Player)) {
                    MessageUtil.sendMessage(sender, plugin.getConfigManager().getMessage(sender, "player_only"));
                    return true;
                }
                Player player = (Player) sender;
                Team team = plugin.getTeamManager().getTeamByPlayer(player.getUniqueId());
                if (team != null) {
                    MemberManageGui.open(plugin, player, 1);
                } else {
                    TeamNotJoinedGui.open(plugin, player);
                }
                break;
            }
            case "create":
                if (checkPlayerOnly(sender)) handleCreate((Player) sender, args);
                break;
            case "disband":
                if (checkPlayerOnly(sender)) handleDisband((Player) sender);
                break;
            case "invite":
                if (checkPlayerOnly(sender)) handleInvite((Player) sender, args);
                break;
            case "accept":
                if (checkPlayerOnly(sender)) handleAccept((Player) sender, args);
                break;
            case "reject":
                if (checkPlayerOnly(sender)) handleReject((Player) sender, args);
                break;
            case "leave":
                if (checkPlayerOnly(sender)) handleLeave((Player) sender);
                break;
            case "kick":
                if (checkPlayerOnly(sender)) handleKick((Player) sender, args);
                break;
            case "promote":
                if (checkPlayerOnly(sender)) handlePromote((Player) sender, args);
                break;
            case "demote":
                if (checkPlayerOnly(sender)) handleDemote((Player) sender, args);
                break;
            case "transfer":
                if (checkPlayerOnly(sender)) handleTransfer((Player) sender, args);
                break;
            case "chat":
            case "c":
            case "msg":
            case "message":
            case "teammsg":
            case "tc":
            case "tm":
                if (checkPlayerOnly(sender)) handleChat((Player) sender, args);
                break;
            case "ff":
            case "friendlyfire":
                if (checkPlayerOnly(sender)) handleFriendlyFire((Player) sender, args);
                break;
            case "ally":
                if (checkPlayerOnly(sender)) handleAlly((Player) sender, args);
                break;
            case "enemy":
                if (checkPlayerOnly(sender)) handleEnemy((Player) sender, args);
                break;
            case "truce":
            case "peace":
                if (checkPlayerOnly(sender)) handleTruce((Player) sender, args);
                break;
            default:
                MessageUtil.sendMessage(sender, plugin.getConfigManager().getMessage(sender, "unknown_command"));
                break;
        }

        return true;
    }

    private boolean checkPlayerOnly(CommandSender sender) {
        if (!(sender instanceof Player)) {
            MessageUtil.sendMessage(sender, plugin.getConfigManager().getMessage(sender, "player_only"));
            return false;
        }
        return true;
    }

    private void sendHelp(CommandSender sender) {
        List<String> lines = plugin.getConfigManager().getMessageList(sender, "help.player", Collections.emptyMap());
        for (String line : lines) {
            MessageUtil.sendMessage(sender, line);
        }
    }

    /**
     * 控制台分页查看全服团队列表
     */
    /**
     * 控制台分页查看全服团队列表
     */
    private void sendConsoleTeamList(CommandSender sender, int page) {
        List<Team> allTeams = new ArrayList<>(plugin.getTeamManager().getAllTeams());
        if (allTeams.isEmpty()) {
            MessageUtil.sendMessage(sender, plugin.getConfigManager().getMessage(sender, "team_list_empty"));
            return;
        }

        int pageSize = 8;
        int totalPages = (int) Math.ceil((double) allTeams.size() / (double) pageSize);
        if (page < 1) page = 1;
        if (page > totalPages) page = totalPages;

        int startIndex = (page - 1) * pageSize;
        int endIndex = Math.min(startIndex + pageSize, allTeams.size());

        Map<String, String> headerMap = new HashMap<>();
        headerMap.put("PAGE", String.valueOf(page));
        headerMap.put("TOTAL", String.valueOf(totalPages));
        MessageUtil.sendMessage(sender, plugin.getConfigManager().getMessage(sender, "team_list_header", headerMap));

        String unknownText = plugin.getConfigManager().getRawMessage(sender, "time_unit.unknown");
        String ffOn = plugin.getConfigManager().getRawMessage(sender, "status.on");
        String ffOff = plugin.getConfigManager().getRawMessage(sender, "status.off");

        for (int i = startIndex; i < endIndex; i++) {
            Team t = allTeams.get(i);
            OfflinePlayer leader = Bukkit.getOfflinePlayer(t.getLeaderUuid());
            String leaderName = leader.getName() != null ? leader.getName() : unknownText;
            String ffStatus = plugin.getConfigManager().isFriendlyFireActive(t) ? ffOn : ffOff;
            int allyCount = plugin.getRelationManager().getAllies(t.getId()).size();
            int enemyCount = plugin.getRelationManager().getEnemies(t.getId()).size();

            Map<String, String> itemMap = new HashMap<>();
            itemMap.put("TEAM", t.getName());
            itemMap.put("LEADER", leaderName);
            itemMap.put("MEMBERS", String.valueOf(t.getMemberCount()));
            itemMap.put("MAX", String.valueOf(plugin.getConfigManager().getMaxMembers()));
            itemMap.put("FF", ffStatus);
            itemMap.put("ALLIES", String.valueOf(allyCount));
            itemMap.put("ENEMIES", String.valueOf(enemyCount));

            MessageUtil.sendMessage(sender, plugin.getConfigManager().getMessage(sender, "team_list_item", itemMap));
        }
        if (page < totalPages) {
            Map<String, String> footerMap = new HashMap<>();
            footerMap.put("NEXT_PAGE", String.valueOf(page + 1));
            MessageUtil.sendMessage(sender, plugin.getConfigManager().getMessage(sender, "team_list_footer", footerMap));
        }
    }

    private void handleCreate(Player player, String[] args) {
        if (args.length < 2) {
            MessageUtil.sendMessage(player, plugin.getConfigManager().getMessage(player, "usage_create"));
            return;
        }

        if (plugin.getTeamManager().isPlayerInTeam(player.getUniqueId())) {
            MessageUtil.sendMessage(player, plugin.getConfigManager().getMessage(player, "team_already_in_team"));
            return;
        }

        long cd = plugin.getTeamManager().getLeaveTeamCooldownRemaining(player.getUniqueId());
        if (cd > 0) {
            Map<String, String> map = new HashMap<>();
            map.put("TIME", TimeUtil.formatDuration(player, cd));
            MessageUtil.sendMessage(player, plugin.getConfigManager().getMessage(player, "cooldown", map));
            return;
        }

        String name = args[1];
        if (!plugin.getTeamManager().isValidTeamName(name)) {
            Map<String, String> map = new HashMap<>();
            map.put("MIN", String.valueOf(plugin.getConfigManager().getNameMinLength()));
            map.put("MAX", String.valueOf(plugin.getConfigManager().getNameMaxLength()));
            MessageUtil.sendMessage(player, plugin.getConfigManager().getMessage(player, "team_create_invalid_name", map));
            return;
        }

        if (plugin.getTeamManager().getTeamByName(name) != null) {
            Map<String, String> map = new HashMap<>();
            map.put("TEAM", name);
            MessageUtil.sendMessage(player, plugin.getConfigManager().getMessage(player, "team_create_already_exists", map));
            return;
        }

        plugin.getTeamManager().createTeam(player, name).thenAccept(team -> {
            if (team != null) {
                Map<String, String> map = new HashMap<>();
                map.put("TEAM", team.getName());
                MessageUtil.sendMessage(player, plugin.getConfigManager().getMessage(player, "team_create_success", map));
            } else {
                MessageUtil.sendMessage(player, plugin.getConfigManager().getMessage(player, "database_error"));
            }
        });
    }

    private void handleDisband(Player player) {
        Team team = plugin.getTeamManager().getTeamByPlayer(player.getUniqueId());
        if (team == null) {
            MessageUtil.sendMessage(player, plugin.getConfigManager().getMessage(player, "team_not_in_team"));
            return;
        }
        if (!team.isLeader(player.getUniqueId())) {
            MessageUtil.sendMessage(player, plugin.getConfigManager().getMessage(player, "team_not_leader"));
            return;
        }
        // 打开二次确认 GUI
        ConfirmGui.open(plugin, player, ConfirmGui.Mode.DISBAND);
    }

    private void handleInvite(Player player, String[] args) {
        if (args.length < 2) {
            MessageUtil.sendMessage(player, plugin.getConfigManager().getMessage(player, "usage_invite"));
            return;
        }

        Team team = plugin.getTeamManager().getTeamByPlayer(player.getUniqueId());
        if (team == null) {
            MessageUtil.sendMessage(player, plugin.getConfigManager().getMessage(player, "team_not_in_team"));
            return;
        }

        TeamMember member = team.getMember(player.getUniqueId());
        if (member == null || !member.getRole().isAtLeast(TeamRole.OFFICER)) {
            MessageUtil.sendMessage(player, plugin.getConfigManager().getMessage(player, "team_not_officer_or_leader"));
            return;
        }

        if (team.getMemberCount() >= plugin.getConfigManager().getMaxMembers()) {
            Map<String, String> map = new HashMap<>();
            map.put("MAX", String.valueOf(plugin.getConfigManager().getMaxMembers()));
            MessageUtil.sendMessage(player, plugin.getConfigManager().getMessage(player, "team_invite_max_members", map));
            return;
        }

        Player target = Bukkit.getPlayer(args[1]);
        if (target == null || !target.isOnline()) {
            Map<String, String> map = new HashMap<>();
            map.put("PLAYER", args[1]);
            MessageUtil.sendMessage(player, plugin.getConfigManager().getMessage(player, "target_player_not_found", map));
            return;
        }

        if (plugin.getTeamManager().isPlayerInTeam(target.getUniqueId())) {
            MessageUtil.sendMessage(player, plugin.getConfigManager().getMessage(player, "team_invite_target_in_team"));
            return;
        }

        if (plugin.getInviteManager().hasValidInvite(target.getUniqueId(), team.getId())) {
            MessageUtil.sendMessage(player, plugin.getConfigManager().getMessage(player, "team_invite_already_sent"));
            return;
        }

        long timeout = plugin.getConfigManager().getInviteTimeout();
        plugin.getInviteManager().addInvite(target.getUniqueId(), team.getId(), player.getUniqueId(), timeout);

        Map<String, String> map = new HashMap<>();
        map.put("PLAYER", target.getName());
        map.put("TEAM", team.getName());
        map.put("TIMEOUT", TimeUtil.formatDuration(player, timeout));

        MessageUtil.sendMessage(player, plugin.getConfigManager().getMessage(player, "team_invite_sent", map));

        Map<String, String> targetMap = new HashMap<>(map);
        targetMap.put("TIMEOUT", TimeUtil.formatDuration(target, timeout));
        MessageUtil.sendMessage(target, plugin.getConfigManager().getMessage(target, "team_invite_received", targetMap));
    }

    private void handleAccept(Player player, String[] args) {
        if (args.length < 2) {
            MessageUtil.sendMessage(player, plugin.getConfigManager().getMessage(player, "usage_accept"));
            return;
        }

        if (plugin.getTeamManager().isPlayerInTeam(player.getUniqueId())) {
            MessageUtil.sendMessage(player, plugin.getConfigManager().getMessage(player, "team_already_in_team"));
            return;
        }

        long cd = plugin.getTeamManager().getLeaveTeamCooldownRemaining(player.getUniqueId());
        if (cd > 0) {
            Map<String, String> map = new HashMap<>();
            map.put("TIME", TimeUtil.formatDuration(player, cd));
            MessageUtil.sendMessage(player, plugin.getConfigManager().getMessage(player, "cooldown", map));
            return;
        }

        Team team = plugin.getTeamManager().getTeamByName(args[1]);
        if (team == null) {
            Map<String, String> map = new HashMap<>();
            map.put("TEAM", args[1]);
            MessageUtil.sendMessage(player, plugin.getConfigManager().getMessage(player, "team_not_found", map));
            return;
        }

        if (team.getMemberCount() >= plugin.getConfigManager().getMaxMembers()) {
            Map<String, String> map = new HashMap<>();
            map.put("MAX", String.valueOf(plugin.getConfigManager().getMaxMembers()));
            MessageUtil.sendMessage(player, plugin.getConfigManager().getMessage(player, "team_invite_max_members", map));
            return;
        }

        if (!plugin.getInviteManager().consumeInvite(player.getUniqueId(), team.getId())) {
            Map<String, String> map = new HashMap<>();
            map.put("TEAM", team.getName());
            MessageUtil.sendMessage(player, plugin.getConfigManager().getMessage(player, "team_invite_no_pending", map));
            return;
        }

        plugin.getTeamManager().addMember(team, player.getUniqueId(), TeamRole.MEMBER).thenAccept(success -> {
            if (success) {
                Map<String, String> map = new HashMap<>();
                map.put("TEAM", team.getName());
                map.put("PLAYER", player.getName());

                MessageUtil.sendMessage(player, plugin.getConfigManager().getMessage(player, "team_join_success", map));

                for (UUID u : team.getMembers().keySet()) {
                    Player p = Bukkit.getPlayer(u);
                    if (p != null && p.isOnline() && !p.getUniqueId().equals(player.getUniqueId())) {
                        MessageUtil.sendMessage(p, plugin.getConfigManager().getMessage(p, "team_join_broadcast", map));
                    }
                }
            } else {
                MessageUtil.sendMessage(player, plugin.getConfigManager().getMessage(player, "database_error"));
            }
        });
    }

    private void handleReject(Player player, String[] args) {
        if (args.length < 2) {
            MessageUtil.sendMessage(player, plugin.getConfigManager().getMessage(player, "usage_reject"));
            return;
        }

        Map<String, String> map = new HashMap<>();
        map.put("TEAM", args[1]);
        Team team = plugin.getTeamManager().getTeamByName(args[1]);
        if (team == null || !plugin.getInviteManager().hasValidInvite(player.getUniqueId(), team.getId())) {
            MessageUtil.sendMessage(player, plugin.getConfigManager().getMessage(player, "team_invite_no_pending", map));
            return;
        }

        plugin.getInviteManager().removeInvite(player.getUniqueId(), team.getId());
        MessageUtil.sendMessage(player, plugin.getConfigManager().getMessage(player, "team_invite_rejected", map));
    }

    private void handleLeave(Player player) {
        ConfirmGui.open(plugin, player, ConfirmGui.Mode.LEAVE);
    }

    private void handleKick(Player player, String[] args) {
        if (args.length < 2) {
            MessageUtil.sendMessage(player, plugin.getConfigManager().getMessage(player, "usage_kick"));
            return;
        }

        Team team = plugin.getTeamManager().getTeamByPlayer(player.getUniqueId());
        if (team == null) {
            MessageUtil.sendMessage(player, plugin.getConfigManager().getMessage(player, "team_not_in_team"));
            return;
        }

        TeamMember actor = team.getMember(player.getUniqueId());
        if (actor == null || !actor.getRole().isAtLeast(TeamRole.OFFICER)) {
            MessageUtil.sendMessage(player, plugin.getConfigManager().getMessage(player, "team_not_officer_or_leader"));
            return;
        }

        TeamMember targetMember = team.getMemberByName(args[1]);
        if (targetMember == null) {
            MessageUtil.sendMessage(player, plugin.getConfigManager().getMessage(player, "team_player_not_in_your_team"));
            return;
        }

        UUID targetUuid = targetMember.getUuid();
        if (targetUuid.equals(player.getUniqueId())) {
            MessageUtil.sendMessage(player, plugin.getConfigManager().getMessage(player, "team_kick_self"));
            return;
        }

        if (!actor.canManage(targetMember)) {
            if (targetMember.isLeader()) {
                MessageUtil.sendMessage(player, plugin.getConfigManager().getMessage(player, "team_kick_leader"));
            } else {
                MessageUtil.sendMessage(player, plugin.getConfigManager().getMessage(player, "no_permission"));
            }
            return;
        }

        ConfirmGui.open(plugin, player, ConfirmGui.Mode.KICK, targetUuid);
    }

    private void handlePromote(Player player, String[] args) {
        if (args.length < 2) {
            MessageUtil.sendMessage(player, plugin.getConfigManager().getMessage(player, "usage_promote"));
            return;
        }

        Team team = plugin.getTeamManager().getTeamByPlayer(player.getUniqueId());
        if (team == null) {
            MessageUtil.sendMessage(player, plugin.getConfigManager().getMessage(player, "team_not_in_team"));
            return;
        }

        TeamMember actor = team.getMember(player.getUniqueId());
        if (actor == null || !actor.isLeader()) {
            MessageUtil.sendMessage(player, plugin.getConfigManager().getMessage(player, "team_not_leader"));
            return;
        }

        TeamMember targetMember = team.getMemberByName(args[1]);
        if (targetMember == null) {
            MessageUtil.sendMessage(player, plugin.getConfigManager().getMessage(player, "team_player_not_in_your_team"));
            return;
        }

        UUID targetUuid = targetMember.getUuid();
        if (targetUuid.equals(player.getUniqueId())) {
            MessageUtil.sendMessage(player, plugin.getConfigManager().getMessage(player, "team_member_cant_manage_self"));
            return;
        }

        if (targetMember.isOfficer()) {
            MessageUtil.sendMessage(player, plugin.getConfigManager().getMessage(player, "team_member_already_officer"));
            return;
        }

        ConfirmGui.open(plugin, player, ConfirmGui.Mode.PROMOTE, targetUuid);
    }

    private void handleDemote(Player player, String[] args) {
        if (args.length < 2) {
            MessageUtil.sendMessage(player, plugin.getConfigManager().getMessage(player, "usage_demote"));
            return;
        }

        Team team = plugin.getTeamManager().getTeamByPlayer(player.getUniqueId());
        if (team == null) {
            MessageUtil.sendMessage(player, plugin.getConfigManager().getMessage(player, "team_not_in_team"));
            return;
        }

        TeamMember actor = team.getMember(player.getUniqueId());
        if (actor == null || !actor.isLeader()) {
            MessageUtil.sendMessage(player, plugin.getConfigManager().getMessage(player, "team_not_leader"));
            return;
        }

        TeamMember targetMember = team.getMemberByName(args[1]);
        if (targetMember == null) {
            MessageUtil.sendMessage(player, plugin.getConfigManager().getMessage(player, "team_player_not_in_your_team"));
            return;
        }

        UUID targetUuid = targetMember.getUuid();
        if (targetUuid.equals(player.getUniqueId())) {
            MessageUtil.sendMessage(player, plugin.getConfigManager().getMessage(player, "team_member_cant_manage_self"));
            return;
        }

        if (targetMember.getRole() == TeamRole.MEMBER) {
            MessageUtil.sendMessage(player, plugin.getConfigManager().getMessage(player, "team_member_already_member"));
            return;
        }

        ConfirmGui.open(plugin, player, ConfirmGui.Mode.DEMOTE, targetUuid);
    }

    private void handleTransfer(Player player, String[] args) {
        if (args.length < 2) {
            MessageUtil.sendMessage(player, plugin.getConfigManager().getMessage(player, "usage_transfer"));
            return;
        }

        Team team = plugin.getTeamManager().getTeamByPlayer(player.getUniqueId());
        if (team == null) {
            MessageUtil.sendMessage(player, plugin.getConfigManager().getMessage(player, "team_not_in_team"));
            return;
        }

        TeamMember actor = team.getMember(player.getUniqueId());
        if (actor == null || !actor.isLeader()) {
            MessageUtil.sendMessage(player, plugin.getConfigManager().getMessage(player, "team_not_leader"));
            return;
        }

        TeamMember targetMember = team.getMemberByName(args[1]);
        if (targetMember == null) {
            MessageUtil.sendMessage(player, plugin.getConfigManager().getMessage(player, "team_player_not_in_your_team"));
            return;
        }

        UUID targetUuid = targetMember.getUuid();
        if (targetUuid.equals(player.getUniqueId())) {
            MessageUtil.sendMessage(player, plugin.getConfigManager().getMessage(player, "team_member_cant_manage_self"));
            return;
        }

        ConfirmGui.open(plugin, player, ConfirmGui.Mode.TRANSFER, targetUuid);
    }

    private void handleChat(Player player, String[] args) {
        Team team = plugin.getTeamManager().getTeamByPlayer(player.getUniqueId());
        if (team == null) {
            MessageUtil.sendMessage(player, plugin.getConfigManager().getMessage(player, "team_not_in_team"));
            return;
        }
        // 全局聊天开关检测
        if (!plugin.getConfigManager().isChatEnabled()) {
            MessageUtil.sendMessage(player, plugin.getConfigManager().getMessage(player, "chat_disabled"));
            return;
        }

        if (args.length > 1) {
            StringBuilder sb = new StringBuilder();
            for (int i = 1; i < args.length; i++) {
                sb.append(args[i]).append(" ");
            }
            plugin.getChatManager().sendTeamChat(player, team, sb.toString().trim());
        } else {
            boolean enabled = plugin.getChatManager().toggleTeamChatMode(player.getUniqueId());
            String key = enabled ? "chat_team_toggle_on" : "chat_team_toggle_off";
            MessageUtil.sendMessage(player, plugin.getConfigManager().getMessage(player, key));
        }
    }

    private void handleFriendlyFire(Player player, String[] args) {
        Team team = plugin.getTeamManager().getTeamByPlayer(player.getUniqueId());
        if (team == null) {
            MessageUtil.sendMessage(player, plugin.getConfigManager().getMessage(player, "team_not_in_team"));
            return;
        }

        TeamMember member = team.getMember(player.getUniqueId());
        boolean isLeader = (member != null && member.getRole() == TeamRole.LEADER);

        if (args.length < 2) {
            String status = plugin.getConfigManager().isFriendlyFireActive(team)
                    ? plugin.getConfigManager().getRawMessage(player, "status.on")
                    : plugin.getConfigManager().getRawMessage(player, "status.off");
            Map<String, String> map = new HashMap<>();
            map.put("STATUS", status);
            MessageUtil.sendMessage(player, plugin.getConfigManager().getMessage(player, "team_ff_status", map));
            return;
        }

        if (!plugin.getConfigManager().isFriendlyFireProtectionEnabled()) {
            MessageUtil.sendMessage(player, plugin.getConfigManager().getMessage(player, "team_ff_system_disabled"));
            return;
        }

        if (!plugin.getConfigManager().isAllowFriendlyFireToggle()) {
            MessageUtil.sendMessage(player, plugin.getConfigManager().getMessage(player, "team_ff_toggle_disabled"));
            return;
        }

        if (!isLeader) {
            MessageUtil.sendMessage(player, plugin.getConfigManager().getMessage(player, "team_not_leader"));
            return;
        }

        long cd = plugin.getTeamManager().getFriendlyFireCooldownRemaining(player.getUniqueId());
        if (cd > 0) {
            Map<String, String> map = new HashMap<>();
            map.put("TIME", TimeUtil.formatDuration(player, cd));
            MessageUtil.sendMessage(player, plugin.getConfigManager().getMessage(player, "cooldown", map));
            return;
        }

        boolean enable = "on".equalsIgnoreCase(args[1]) || "true".equalsIgnoreCase(args[1]) || "1".equals(args[1]);
        plugin.getTeamManager().setFriendlyFire(team, enable, player.getUniqueId()).thenAccept(success -> {
            if (success) {
                String key = enable ? "team_ff_toggle_on" : "team_ff_toggle_off";
                MessageUtil.sendMessage(player, plugin.getConfigManager().getMessage(player, key));
            } else {
                SoundUtil.playError(player);
                MessageUtil.sendMessage(player, plugin.getConfigManager().getMessage(player, "database_error"));
            }
        });
    }

    private void handleAlly(Player player, String[] args) {
        if (args.length < 2) {
            MessageUtil.sendMessage(player, plugin.getConfigManager().getMessage(player, "usage_ally"));
            return;
        }

        Team myTeam = plugin.getTeamManager().getTeamByPlayer(player.getUniqueId());
        if (myTeam == null) {
            MessageUtil.sendMessage(player, plugin.getConfigManager().getMessage(player, "team_not_in_team"));
            return;
        }

        TeamMember member = myTeam.getMember(player.getUniqueId());
        if (member == null || member.getRole() != TeamRole.LEADER) {
            MessageUtil.sendMessage(player, plugin.getConfigManager().getMessage(player, "team_not_leader"));
            return;
        }

        String action = args[1].toLowerCase();
        if (args.length < 3) {
            if ("add".equals(action)) {
                TeamSelectGui.open(plugin, player, TeamSelectGui.SelectMode.ALLY, 1);
                return;
            }
            MessageUtil.sendMessage(player, plugin.getConfigManager().getMessage(player, "ally_specify_target"));
            return;
        }

        String targetTeamName = args[2];
        Team targetTeam = plugin.getTeamManager().getTeamByName(targetTeamName);
        if (targetTeam == null) {
            Map<String, String> map = new HashMap<>();
            map.put("TEAM", targetTeamName);
            MessageUtil.sendMessage(player, plugin.getConfigManager().getMessage(player, "team_not_found", map));
            return;
        }

        if (myTeam.getId() == targetTeam.getId()) {
            MessageUtil.sendMessage(player, plugin.getConfigManager().getMessage(player, "ally_cant_ally_self"));
            return;
        }

        switch (action) {
            case "add": {
                if (plugin.getRelationManager().isAlly(myTeam.getId(), targetTeam.getId())) {
                    Map<String, String> map = new HashMap<>();
                    map.put("TEAM", targetTeam.getName());
                    MessageUtil.sendMessage(player, plugin.getConfigManager().getMessage(player, "ally_already_allied", map));
                    return;
                }

                if (plugin.getRelationManager().getAllies(myTeam.getId()).size() >= plugin.getConfigManager()
                        .getMaxAllies()) {
                    Map<String, String> map = new HashMap<>();
                    map.put("MAX", String.valueOf(plugin.getConfigManager().getMaxAllies()));
                    MessageUtil.sendMessage(player, plugin.getConfigManager().getMessage(player, "ally_max_reached", map));
                    return;
                }

                if (plugin.getRelationManager().getAllies(targetTeam.getId()).size() >= plugin.getConfigManager()
                        .getMaxAllies()) {
                    MessageUtil.sendMessage(player, plugin.getConfigManager().getMessage(player, "ally_target_max_reached"));
                    return;
                }

                if (plugin.getRelationManager().hasPendingAllyRequest(myTeam.getId(), targetTeam.getId())) {
                    MessageUtil.sendMessage(player, plugin.getConfigManager().getMessage(player, "ally_already_requested"));
                    return;
                }

                long timeout = plugin.getConfigManager().getAllyRequestTimeout();
                plugin.getRelationManager().sendAllyRequest(myTeam.getId(), targetTeam.getId(), timeout);

                Map<String, String> map = new HashMap<>();
                map.put("TEAM", targetTeam.getName());
                MessageUtil.sendMessage(player, plugin.getConfigManager().getMessage(player, "ally_request_sent", map));

                Player targetLeader = Bukkit.getPlayer(targetTeam.getLeaderUuid());
                if (targetLeader != null && targetLeader.isOnline()) {
                    Map<String, String> reqMap = new HashMap<>();
                    reqMap.put("TEAM", myTeam.getName());
                    MessageUtil.sendMessage(targetLeader,
                            plugin.getConfigManager().getMessage(targetLeader, "ally_request_received", reqMap));
                }
                break;
            }
            case "accept": {
                if (!plugin.getRelationManager().hasPendingAllyRequest(targetTeam.getId(), myTeam.getId())) {
                    Map<String, String> map = new HashMap<>();
                    map.put("TEAM", targetTeam.getName());
                    MessageUtil.sendMessage(player,
                            plugin.getConfigManager().getMessage(player, "ally_no_pending_request", map));
                    return;
                }

                plugin.getRelationManager().acceptAllyRequest(targetTeam.getId(), myTeam.getId())
                        .thenAccept(success -> {
                            if (success) {
                                Map<String, String> map = new HashMap<>();
                                map.put("TEAM", targetTeam.getName());
                                map.put("TEAM1", myTeam.getName());
                                map.put("TEAM2", targetTeam.getName());

                                MessageUtil.sendMessage(player,
                                        plugin.getConfigManager().getMessage(player, "ally_established", map));

                                Player targetLeader = Bukkit.getPlayer(targetTeam.getLeaderUuid());
                                if (targetLeader != null && targetLeader.isOnline()) {
                                    Map<String, String> m2 = new HashMap<>();
                                    m2.put("TEAM", myTeam.getName());
                                    MessageUtil.sendMessage(targetLeader,
                                            plugin.getConfigManager().getMessage(targetLeader, "ally_established", m2));
                                }
                            } else {
                                SoundUtil.playError(player);
                                MessageUtil.sendMessage(player, plugin.getConfigManager().getMessage(player, "database_error"));
                            }
                        });
                break;
            }
            case "remove": {
                if (!plugin.getRelationManager().isAlly(myTeam.getId(), targetTeam.getId())) {
                    Map<String, String> map = new HashMap<>();
                    map.put("TEAM", targetTeam.getName());
                    MessageUtil.sendMessage(player, plugin.getConfigManager().getMessage(player, "ally_not_allied", map));
                    return;
                }

                plugin.getRelationManager().removeAlly(myTeam.getId(), targetTeam.getId()).thenAccept(success -> {
                    if (success) {
                        Map<String, String> map = new HashMap<>();
                        map.put("TEAM", targetTeam.getName());
                        MessageUtil.sendMessage(player,
                                plugin.getConfigManager().getMessage(player, "ally_remove_success", map));
                    } else {
                        SoundUtil.playError(player);
                        MessageUtil.sendMessage(player, plugin.getConfigManager().getMessage(player, "database_error"));
                    }
                });
                break;
            }
            default:
                MessageUtil.sendMessage(player, plugin.getConfigManager().getMessage(player, "ally_unknown_sub"));
                break;
        }
    }

    private void handleEnemy(Player player, String[] args) {
        if (args.length < 2) {
            MessageUtil.sendMessage(player, plugin.getConfigManager().getMessage(player, "usage_enemy"));
            return;
        }

        Team myTeam = plugin.getTeamManager().getTeamByPlayer(player.getUniqueId());
        if (myTeam == null) {
            MessageUtil.sendMessage(player, plugin.getConfigManager().getMessage(player, "team_not_in_team"));
            return;
        }

        TeamMember member = myTeam.getMember(player.getUniqueId());
        if (member == null || !member.getRole().isAtLeast(TeamRole.OFFICER)) {
            MessageUtil.sendMessage(player, plugin.getConfigManager().getMessage(player, "team_not_officer_or_leader"));
            return;
        }

        String action = args[1].toLowerCase();
        if (args.length < 3) {
            if ("add".equals(action)) {
                TeamSelectGui.open(plugin, player, TeamSelectGui.SelectMode.ENEMY, 1);
                return;
            }
            MessageUtil.sendMessage(player, plugin.getConfigManager().getMessage(player, "enemy_specify_target"));
            return;
        }

        String targetTeamName = args[2];
        Team targetTeam = plugin.getTeamManager().getTeamByName(targetTeamName);
        if (targetTeam == null) {
            Map<String, String> map = new HashMap<>();
            map.put("TEAM", targetTeamName);
            MessageUtil.sendMessage(player, plugin.getConfigManager().getMessage(player, "team_not_found", map));
            return;
        }

        if (myTeam.getId() == targetTeam.getId()) {
            MessageUtil.sendMessage(player, plugin.getConfigManager().getMessage(player, "enemy_add_self"));
            return;
        }

        if (action.equals("add")) {
            if (plugin.getRelationManager().isAlly(myTeam.getId(), targetTeam.getId())) {
                MessageUtil.sendMessage(player, plugin.getConfigManager().getMessage(player, "enemy_cant_enemy_ally"));
                return;
            }

            if (plugin.getRelationManager().isUnderPostWarProtection(myTeam.getId(), targetTeam.getId())) {
                long remaining = plugin.getRelationManager().getPostWarProtectionRemainingSeconds(myTeam.getId(), targetTeam.getId());
                Map<String, String> map = new HashMap<>();
                map.put("TEAM", targetTeam.getName());
                map.put("TIME", TimeUtil.formatDuration(player, remaining));
                MessageUtil.sendMessage(player, plugin.getConfigManager().getMessage(player, "enemy_post_war_protected", map));
                return;
            }

            if (plugin.getRelationManager().isDeclaredEnemy(myTeam.getId(), targetTeam.getId())) {
                Map<String, String> map = new HashMap<>();
                map.put("TEAM", targetTeam.getName());
                MessageUtil.sendMessage(player, plugin.getConfigManager().getMessage(player, "enemy_already_enemy", map));
                return;
            }

            if (plugin.getRelationManager().getDeclaredEnemies(myTeam.getId()).size() >= plugin.getConfigManager()
                    .getMaxEnemies()) {
                Map<String, String> map = new HashMap<>();
                map.put("MAX", String.valueOf(plugin.getConfigManager().getMaxEnemies()));
                MessageUtil.sendMessage(player, plugin.getConfigManager().getMessage(player, "enemy_max_reached", map));
                return;
            }

            plugin.getRelationManager().addEnemy(myTeam.getId(), targetTeam.getId()).thenAccept(success -> {
                if (success) {
                    Map<String, String> map = new HashMap<>();
                    map.put("TEAM", targetTeam.getName());
                    MessageUtil.sendMessage(player, plugin.getConfigManager().getMessage(player, "enemy_add_success", map));

                    // 向目标团队在线成员广播宣战提示
                    for (UUID u : targetTeam.getMembers().keySet()) {
                        Player p = Bukkit.getPlayer(u);
                        if (p != null && p.isOnline()) {
                            SoundUtil.playWarning(p);
                            Map<String, String> enemyNotify = new HashMap<>();
                            enemyNotify.put("TEAM", myTeam.getName());
                            MessageUtil.sendMessage(p, plugin.getConfigManager().getMessage(p, "enemy_declared_notify", enemyNotify));
                        }
                    }
                } else {
                    SoundUtil.playError(player);
                    MessageUtil.sendMessage(player, plugin.getConfigManager().getMessage(player, "database_error"));
                }
            });
        } else if (action.equals("remove")) {
            Map<String, String> map = new HashMap<>();
            map.put("TEAM", targetTeam.getName());
            MessageUtil.sendMessage(player, plugin.getConfigManager().getMessage(player, "enemy_cannot_unilateral_remove", map));
        }
    }

    private void handleTruce(Player player, String[] args) {
        Team myTeam = plugin.getTeamManager().getTeamByPlayer(player.getUniqueId());
        if (myTeam == null) {
            MessageUtil.sendMessage(player, plugin.getConfigManager().getMessage(player, "team_not_in_team"));
            return;
        }

        if (args.length < 2) {
            MessageUtil.sendMessage(player, plugin.getConfigManager().getMessage(player, "usage_truce"));
            return;
        }

        String action = args[1].toLowerCase();

        // 1. 查看停战求和与保护状态列表
        if (action.equals("list")) {
            List<Integer> receivedIds = plugin.getRelationManager().getPendingTruceRequestsTo(myTeam.getId());
            List<Integer> sentIds = plugin.getRelationManager().getPendingTruceRequestsFrom(myTeam.getId());
            Map<Integer, Long> protections = plugin.getRelationManager().getActivePostWarProtectionsFor(myTeam.getId());

            if (receivedIds.isEmpty() && sentIds.isEmpty() && protections.isEmpty()) {
                MessageUtil.sendMessage(player, plugin.getConfigManager().getMessage(player, "truce_list_empty"));
                return;
            }

            MessageUtil.sendMessage(player, plugin.getConfigManager().getMessage(player, "truce_list_header"));

            for (Integer reqId : receivedIds) {
                Team t = plugin.getTeamManager().getTeamById(reqId);
                if (t != null) {
                    long rem = plugin.getRelationManager().getTruceRequestRemainingSeconds(reqId, myTeam.getId());
                    Map<String, String> map = new HashMap<>();
                    map.put("TEAM", t.getName());
                    map.put("TIME", TimeUtil.formatDuration(player, rem));
                    MessageUtil.sendMessage(player, plugin.getConfigManager().getMessage(player, "truce_list_request_item", map));
                }
            }

            for (Integer sentId : sentIds) {
                Team t = plugin.getTeamManager().getTeamById(sentId);
                if (t != null) {
                    long rem = plugin.getRelationManager().getTruceRequestRemainingSeconds(myTeam.getId(), sentId);
                    Map<String, String> map = new HashMap<>();
                    map.put("TEAM", t.getName());
                    map.put("TIME", TimeUtil.formatDuration(player, rem));
                    MessageUtil.sendMessage(player, plugin.getConfigManager().getMessage(player, "truce_list_sent_item", map));
                }
            }

            for (Map.Entry<Integer, Long> entry : protections.entrySet()) {
                Team t = plugin.getTeamManager().getTeamById(entry.getKey());
                String tName = (t != null) ? t.getName() : ("#" + entry.getKey());
                Map<String, String> map = new HashMap<>();
                map.put("TEAM", tName);
                map.put("TIME", TimeUtil.formatDuration(player, entry.getValue()));
                MessageUtil.sendMessage(player, plugin.getConfigManager().getMessage(player, "truce_list_protection_item", map));
            }
            return;
        }

        // 管理员/队长权限校验
        if (!PermissionUtil.isOfficerOrLeader(player, myTeam)) {
            MessageUtil.sendMessage(player, plugin.getConfigManager().getMessage(player, "permission_denied_officer"));
            return;
        }

        if (args.length < 3) {
            MessageUtil.sendMessage(player, plugin.getConfigManager().getMessage(player, "truce_specify_target"));
            return;
        }

        String targetTeamName = args[2];
        Team targetTeam = plugin.getTeamManager().getTeamByName(targetTeamName);
        if (targetTeam == null) {
            Map<String, String> map = new HashMap<>();
            map.put("TEAM", targetTeamName);
            MessageUtil.sendMessage(player, plugin.getConfigManager().getMessage(player, "team_not_found", map));
            return;
        }

        if (myTeam.getId() == targetTeam.getId()) {
            MessageUtil.sendMessage(player, plugin.getConfigManager().getMessage(player, "truce_cant_self"));
            return;
        }

        switch (action) {
            case "request":
            case "send": {
                if (!plugin.getRelationManager().isEnemy(myTeam.getId(), targetTeam.getId())) {
                    Map<String, String> map = new HashMap<>();
                    map.put("TEAM", targetTeam.getName());
                    MessageUtil.sendMessage(player, plugin.getConfigManager().getMessage(player, "truce_not_enemy", map));
                    return;
                }

                // 若对方已向我方发送求和申请，直接达成停战协议
                if (plugin.getRelationManager().hasPendingTruceRequest(targetTeam.getId(), myTeam.getId())) {
                    executeAcceptTruce(player, myTeam, targetTeam);
                    return;
                }

                if (plugin.getRelationManager().hasPendingTruceRequest(myTeam.getId(), targetTeam.getId())) {
                    Map<String, String> map = new HashMap<>();
                    map.put("TEAM", targetTeam.getName());
                    MessageUtil.sendMessage(player, plugin.getConfigManager().getMessage(player, "truce_already_requested", map));
                    return;
                }

                plugin.getRelationManager().sendTruceRequest(myTeam.getId(), targetTeam.getId()).thenAccept(success -> {
                    if (success) {
                        SoundUtil.playSuccess(player);
                        Map<String, String> map = new HashMap<>();
                        map.put("TEAM", targetTeam.getName());
                        MessageUtil.sendMessage(player, plugin.getConfigManager().getMessage(player, "truce_request_sent", map));

                        Map<String, String> notifyMap = new HashMap<>();
                        notifyMap.put("TEAM", myTeam.getName());
                        for (UUID u : targetTeam.getMembers().keySet()) {
                            Player p = Bukkit.getPlayer(u);
                            if (p != null && p.isOnline()) {
                                SoundUtil.playDing(p);
                                MessageUtil.sendMessage(p, plugin.getConfigManager().getMessage(p, "truce_request_received", notifyMap));
                            }
                        }
                    } else {
                        SoundUtil.playError(player);
                        MessageUtil.sendMessage(player, plugin.getConfigManager().getMessage(player, "database_error"));
                    }
                });
                break;
            }
            case "accept": {
                if (!plugin.getRelationManager().hasPendingTruceRequest(targetTeam.getId(), myTeam.getId())) {
                    Map<String, String> map = new HashMap<>();
                    map.put("TEAM", targetTeam.getName());
                    MessageUtil.sendMessage(player, plugin.getConfigManager().getMessage(player, "truce_no_pending_request", map));
                    return;
                }
                executeAcceptTruce(player, myTeam, targetTeam);
                break;
            }
            case "deny":
            case "reject": {
                if (!plugin.getRelationManager().hasPendingTruceRequest(targetTeam.getId(), myTeam.getId())) {
                    Map<String, String> map = new HashMap<>();
                    map.put("TEAM", targetTeam.getName());
                    MessageUtil.sendMessage(player, plugin.getConfigManager().getMessage(player, "truce_no_pending_request", map));
                    return;
                }
                plugin.getRelationManager().denyTruceRequest(targetTeam.getId(), myTeam.getId());
                SoundUtil.playDing(player);

                Map<String, String> map = new HashMap<>();
                map.put("TEAM", targetTeam.getName());
                MessageUtil.sendMessage(player, plugin.getConfigManager().getMessage(player, "truce_denied", map));

                Map<String, String> notifyMap = new HashMap<>();
                notifyMap.put("TEAM", myTeam.getName());
                for (UUID u : targetTeam.getMembers().keySet()) {
                    Player p = Bukkit.getPlayer(u);
                    if (p != null && p.isOnline()) {
                        MessageUtil.sendMessage(p, plugin.getConfigManager().getMessage(p, "truce_denied_notify", notifyMap));
                    }
                }
                break;
            }
            case "cancel": {
                if (!plugin.getRelationManager().hasPendingTruceRequest(myTeam.getId(), targetTeam.getId())) {
                    Map<String, String> map = new HashMap<>();
                    map.put("TEAM", targetTeam.getName());
                    MessageUtil.sendMessage(player, plugin.getConfigManager().getMessage(player, "truce_cancel_no_request", map));
                    return;
                }
                plugin.getRelationManager().cancelTruceRequest(myTeam.getId(), targetTeam.getId());
                SoundUtil.playDing(player);

                Map<String, String> map = new HashMap<>();
                map.put("TEAM", targetTeam.getName());
                MessageUtil.sendMessage(player, plugin.getConfigManager().getMessage(player, "truce_cancel_success", map));
                break;
            }
            default:
                MessageUtil.sendMessage(player, plugin.getConfigManager().getMessage(player, "truce_unknown_sub"));
                break;
        }
    }

    private void executeAcceptTruce(Player player, Team myTeam, Team targetTeam) {
        int protectionSeconds = plugin.getConfigManager().getPostWarProtectionSeconds();
        plugin.getRelationManager().acceptTruceRequest(targetTeam.getId(), myTeam.getId()).thenAccept(success -> {
            if (success) {
                SoundUtil.playSuccess(player);
                Map<String, String> bcMap = new HashMap<>();
                bcMap.put("TEAM1", targetTeam.getName());
                bcMap.put("TEAM2", myTeam.getName());

                // 全服广播
                for (Player p : Bukkit.getOnlinePlayers()) {
                    MessageUtil.sendMessage(p, plugin.getConfigManager().getMessage(p, "truce_established_broadcast", bcMap));
                }

                // 通知发起方团队成员
                Map<String, String> toTargetMap = new HashMap<>();
                toTargetMap.put("TEAM", myTeam.getName());
                for (UUID u : targetTeam.getMembers().keySet()) {
                    Player p = Bukkit.getPlayer(u);
                    if (p != null && p.isOnline()) {
                        SoundUtil.playSuccess(p);
                        MessageUtil.sendMessage(p, plugin.getConfigManager().getMessage(p, "truce_established", toTargetMap));
                        if (protectionSeconds > 0) {
                            Map<String, String> protMap = new HashMap<>();
                            protMap.put("TIME", TimeUtil.formatDuration(p, protectionSeconds));
                            MessageUtil.sendMessage(p, plugin.getConfigManager().getMessage(p, "truce_protection_started", protMap));
                        }
                    }
                }

                // 通知我方团队成员
                Map<String, String> toMyMap = new HashMap<>();
                toMyMap.put("TEAM", targetTeam.getName());
                for (UUID u : myTeam.getMembers().keySet()) {
                    Player p = Bukkit.getPlayer(u);
                    if (p != null && p.isOnline()) {
                        SoundUtil.playSuccess(p);
                        MessageUtil.sendMessage(p, plugin.getConfigManager().getMessage(p, "truce_established", toMyMap));
                        if (protectionSeconds > 0) {
                            Map<String, String> protMap = new HashMap<>();
                            protMap.put("TIME", TimeUtil.formatDuration(p, protectionSeconds));
                            MessageUtil.sendMessage(p, plugin.getConfigManager().getMessage(p, "truce_protection_started", protMap));
                        }
                    }
                }
            } else {
                SoundUtil.playError(player);
                MessageUtil.sendMessage(player, plugin.getConfigManager().getMessage(player, "database_error"));
            }
        });
    }

    private void handleInfo(CommandSender sender, String[] args) {
        Team team;
        if (args.length > 1) {
            team = plugin.getTeamManager().getTeamByName(args[1]);
        } else {
            if (!(sender instanceof Player)) {
                MessageUtil.sendMessage(sender, plugin.getConfigManager().getMessage(sender, "usage_info"));
                return;
            }
            team = plugin.getTeamManager().getTeamByPlayer(((Player) sender).getUniqueId());
        }

        if (team == null) {
            if (args.length > 1) {
                Map<String, String> notFoundMap = new HashMap<>();
                notFoundMap.put("TEAM", args[1]);
                MessageUtil.sendMessage(sender, plugin.getConfigManager().getMessage(sender, "team_not_found", notFoundMap));
            } else {
                MessageUtil.sendMessage(sender, plugin.getConfigManager().getMessage(sender, "team_not_in_team"));
            }
            return;
        }

        OfflinePlayer leader = Bukkit.getOfflinePlayer(team.getLeaderUuid());
        String leaderName = leader.getName() != null ? leader.getName() : plugin.getConfigManager().getRawMessage(sender, "time_unit.unknown");

        List<Integer> allyIds = plugin.getRelationManager().getAllies(team.getId());
        List<Integer> enemyIds = plugin.getRelationManager().getEnemies(team.getId());

        String ffStatus = plugin.getConfigManager().isFriendlyFireActive(team)
                ? plugin.getConfigManager().getRawMessage(sender, "status.on")
                : plugin.getConfigManager().getRawMessage(sender, "status.off");

        Map<String, String> map = new HashMap<>();
        map.put("TEAM", team.getName());
        map.put("LEADER", leaderName);
        map.put("COUNT", String.valueOf(team.getMemberCount()));
        map.put("FF", ffStatus);
        map.put("ALLIES", String.valueOf(allyIds.size()));
        map.put("ENEMIES", String.valueOf(enemyIds.size()));
        map.put("DATE", TimeUtil.formatDate(sender, team.getCreatedAt()));

        List<String> lines = plugin.getConfigManager().getMessageList(sender, "team_info", map);
        for (String line : lines) {
            MessageUtil.sendMessage(sender, line);
        }
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        List<String> list = new ArrayList<>();
        if (args.length == 1) {
            list.addAll(Arrays.asList("help", "list", "menu", "gui", "members", "create", "disband", "invite", "accept",
                    "reject", "leave", "kick", "promote", "demote", "transfer", "chat", "msg", "ff", "ally", "enemy",
                    "truce", "peace", "info", "lang"));
            return filter(list, args[0]);
        }

        if (args.length >= 2) {
            String sub = args[0].toLowerCase();
            if ("lang".equals(sub) || "language".equals(sub)) {
                return TeamLangCommand.getTabCompletions(plugin, sender, Arrays.copyOfRange(args, 1, args.length));
            }
        }

        if (args.length == 2) {
            String sub = args[0].toLowerCase();
            switch (sub) {
                case "invite":
                    return filter(Bukkit.getOnlinePlayers().stream().map(p -> p.getName()).collect(Collectors.toList()),
                            args[1]);
                case "kick":
                case "promote":
                case "demote":
                case "transfer":
                    if (sender instanceof Player) {
                        Team team = plugin.getTeamManager().getTeamByPlayer(((Player) sender).getUniqueId());
                        if (team != null) {
                            return filter(team.getMembers().keySet().stream()
                                    .map(id -> Bukkit.getOfflinePlayer(id))
                                    .map(op -> op.getName())
                                    .filter(Objects::nonNull)
                                    .collect(Collectors.toList()), args[1]);
                        }
                    }
                    break;
                case "ff":
                    return filter(Arrays.asList("on", "off"), args[1]);
                case "ally":
                    return filter(Arrays.asList("add", "accept", "remove"), args[1]);
                case "enemy":
                    return filter(Arrays.asList("add", "remove"), args[1]);
                case "truce":
                case "peace":
                    return filter(Arrays.asList("request", "accept", "deny", "cancel", "list"), args[1]);
                case "accept":
                case "reject":
                case "info":
                    return filter(plugin.getTeamManager().getAllTeams().stream().map(t -> t.getName())
                            .collect(Collectors.toList()), args[1]);
            }
        }

        if (args.length == 3) {
            String sub = args[0].toLowerCase();
            if ("ally".equals(sub) || "enemy".equals(sub)) {
                return filter(plugin.getTeamManager().getAllTeams().stream().map(t -> t.getName())
                        .collect(Collectors.toList()), args[2]);
            }
            if ("truce".equals(sub) || "peace".equals(sub)) {
                String action = args[1].toLowerCase();
                if (sender instanceof Player) {
                    Team myTeam = plugin.getTeamManager().getTeamByPlayer(((Player) sender).getUniqueId());
                    if (myTeam != null) {
                        if ("request".equals(action) || "send".equals(action)) {
                            return filter(plugin.getRelationManager().getEnemies(myTeam.getId()).stream()
                                    .map(id -> plugin.getTeamManager().getTeamById(id))
                                    .filter(Objects::nonNull)
                                    .map(t -> t.getName())
                                    .collect(Collectors.toList()), args[2]);
                        } else if ("accept".equals(action) || "deny".equals(action) || "reject".equals(action)) {
                            return filter(plugin.getRelationManager().getPendingTruceRequestsTo(myTeam.getId()).stream()
                                    .map(id -> plugin.getTeamManager().getTeamById(id))
                                    .filter(Objects::nonNull)
                                    .map(t -> t.getName())
                                    .collect(Collectors.toList()), args[2]);
                        } else if ("cancel".equals(action)) {
                            return filter(plugin.getRelationManager().getPendingTruceRequestsFrom(myTeam.getId()).stream()
                                    .map(id -> plugin.getTeamManager().getTeamById(id))
                                    .filter(Objects::nonNull)
                                    .map(t -> t.getName())
                                    .collect(Collectors.toList()), args[2]);
                        }
                    }
                }
                return filter(plugin.getTeamManager().getAllTeams().stream().map(t -> t.getName())
                        .collect(Collectors.toList()), args[2]);
            }
        }

        return list;
    }

    private List<String> filter(List<String> raw, String prefix) {
        if (prefix == null || prefix.isEmpty())
            return raw;
        return raw.stream().filter(s -> s.toLowerCase().startsWith(prefix.toLowerCase())).collect(Collectors.toList());
    }
}
