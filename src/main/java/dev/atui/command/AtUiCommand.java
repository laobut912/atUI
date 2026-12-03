package dev.atui.command;

import dev.atui.AtUiPlugin;
import dev.atui.economy.EconomyBridge;
import dev.atui.map.Waypoint;
import dev.atui.model.PageMode;
import dev.atui.model.UiColor;
import dev.atui.model.UiPage;
import dev.atui.pack.BuiltPack;
import dev.atui.pack.ExternalPackDetector;
import dev.atui.pack.FontDownloader;
import dev.atui.pack.PackMerger;
import dev.atui.session.PlayerUiSession;
import dev.atui.session.SharedSession;
import dev.atui.session.SharedSessionManager;
import dev.atui.world.WallFacing;
import dev.atui.world.WorldScreen;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * Command handler and tab completer for {@code /atui} (alias {@code /ui}).
 */
public final class AtUiCommand implements CommandExecutor, TabCompleter {

    private static final MiniMessage MINI = MiniMessage.miniMessage();
    private static final String PREFIX = "<gradient:#38bdf8:#818cf8><bold>atUI</bold></gradient> <dark_gray>»</dark_gray> ";

    private final AtUiPlugin plugin;

    public AtUiCommand(AtUiPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length == 0 || args[0].equalsIgnoreCase("help")) {
            sendHelp(sender);
            return true;
        }

        String sub = args[0].toLowerCase(Locale.ROOT);
        switch (sub) {
            case "open" -> handleOpen(sender, args);
            case "close" -> handleClose(sender, args);
            case "hud" -> handleHud(sender, args);
            case "list" -> handleList(sender);
            case "pack" -> handlePack(sender, args);
            case "screen" -> handleScreen(sender, args);
            case "waypoint", "wp" -> handleWaypoint(sender, args);
            case "invite" -> handleInvite(sender, args);
            case "font" -> handleFont(sender, args);
            case "eco", "economy" -> handleEconomy(sender, args);
            case "reload" -> handleReload(sender);
            case "editor" -> handleEditor(sender, args);
            case "sensitivity", "sens" -> handleSensitivity(sender, args);
            default -> sendHelp(sender);
        }
        return true;
    }

    private void handleOpen(CommandSender sender, String[] args) {
        if (!sender.hasPermission("atui.command.open")) {
            msg(sender, "<red>Bạn không có quyền sử dụng lệnh này.</red>");
            return;
        }
        if (args.length < 2) {
            msg(sender, "<yellow>Cách dùng:</yellow> <white>/atui open <page> [player]</white>");
            return;
        }

        String pageId = args[1];
        Player target;
        if (args.length >= 3) {
            if (!sender.hasPermission("atui.command.open.others")) {
                msg(sender, "<red>Bạn không có quyền mở UI cho người chơi khác.</red>");
                return;
            }
            target = Bukkit.getPlayerExact(args[2]);
            if (target == null) {
                msg(sender, "<red>Không tìm thấy người chơi:</red> <white>" + args[2] + "</white>");
                return;
            }
        } else if (sender instanceof Player p) {
            target = p;
        } else {
            msg(sender, "<red>Console cần chỉ định tên người chơi: /atui open <page> <player></red>");
            return;
        }

        Optional<UiPage> pageOpt = plugin.pageRegistry().get(pageId);
        if (pageOpt.isEmpty()) {
            msg(sender, "<red>Không tìm thấy trang UI:</red> <white>" + pageId + "</white>");
            return;
        }

        boolean ok = plugin.sessions().openPage(target, pageOpt.get().id());
        if (ok) {
            msg(sender, "<green>Đã mở</green> <aqua>" + pageOpt.get().id() + "</aqua> <gray>(" + pageOpt.get().mode() + ")</gray>"
                    + (target.equals(sender) ? "" : " <gray>cho</gray> <white>" + target.getName() + "</white>") + ".");
        } else {
            msg(sender, "<red>Không thể mở trang</red> <white>" + pageId + "</white> <gray>(thiếu quyền hoặc bị hủy bởi sự kiện).</gray>");
        }
    }

    private void handleClose(CommandSender sender, String[] args) {
        if (!sender.hasPermission("atui.command.close")) {
            msg(sender, "<red>Bạn không có quyền sử dụng lệnh này.</red>");
            return;
        }

        Player target;
        String optionalPage = null;

        if (args.length >= 3) {
            if (!sender.hasPermission("atui.command.close.others")) {
                msg(sender, "<red>Bạn không có quyền đóng UI của người chơi khác.</red>");
                return;
            }
            optionalPage = args[1];
            target = Bukkit.getPlayerExact(args[2]);
        } else if (args.length == 2) {
            Player maybePlayer = Bukkit.getPlayerExact(args[1]);
            if (maybePlayer != null && sender.hasPermission("atui.command.close.others") && !(sender instanceof Player p && p.equals(maybePlayer))) {
                target = maybePlayer;
            } else if (sender instanceof Player p) {
                optionalPage = args[1];
                target = p;
            } else {
                target = maybePlayer;
            }
        } else if (sender instanceof Player p) {
            target = p;
        } else {
            msg(sender, "<red>Console cần chỉ định người chơi: /atui close [page] <player></red>");
            return;
        }

        if (target == null) {
            msg(sender, "<red>Không tìm thấy người chơi mục tiêu.</red>");
            return;
        }

        boolean closed = optionalPage != null
                ? (plugin.sessions().closeHud(target, optionalPage) || plugin.sessions().closeScreen(target))
                : plugin.sessions().closeScreen(target);

        if (closed) {
            msg(sender, "<green>Đã đóng giao diện cho</green> <white>" + target.getName() + "</white>.");
        } else {
            msg(sender, "<gray>Không có giao diện nào đang mở.</gray>");
        }
    }

    private void handleHud(CommandSender sender, String[] args) {
        if (!(sender instanceof Player player)) {
            msg(sender, "<red>Lệnh này chỉ dành cho người chơi.</red>");
            return;
        }
        if (!player.hasPermission("atui.command.hud")) {
            msg(player, "<red>Bạn không có quyền chỉnh HUD.</red>");
            return;
        }
        if (args.length < 2 || args[1].equalsIgnoreCase("list")) {
            PlayerUiSession session = plugin.sessions().getOrCreate(player);
            List<UiPage> huds = plugin.pageRegistry().byMode(PageMode.HUD);
            if (huds.isEmpty()) {
                msg(player, "<gray>Chưa có HUD nào được tải.</gray>");
                return;
            }
            msg(player, "<aqua>Danh sách HUD cá nhân:</aqua>");
            for (UiPage hud : huds) {
                boolean active = session.activeHudIds().contains(hud.id());
                var layout = session.prefs().layoutFor(hud.id());
                String badge = active ? "<green>[BẬT]</green>" : "<red>[TẮT]</red>";
                player.sendMessage(MINI.deserialize("  " + badge + " <white>" + hud.id() + "</white> <gray>- " + hud.title()
                        + " | Theme:</gray> <yellow>" + hud.normalizeTheme(layout.theme())
                        + "</yellow> <gray>| Offset:</gray> <aqua>(" + layout.offsetX() + "," + layout.offsetY() + ")</aqua>"));
            }
            return;
        }

        String action = args[1].toLowerCase(Locale.ROOT);
        if (action.equals("editor") || action.equals("edit")) {
            String targetHud = args.length >= 3 ? args[2] : null;
            if (plugin.sessions().openHudEditor(player, targetHud)) {
                msg(player, "<green>Đã mở In-Game HUD Editor!</green> <gray>Di chuyển chuột để kéo HUD, Left-Click đổi HUD, Right-Click đổi Theme, Q ẩn/hiện, F reset, Shift lưu & thoát.</gray>");
            } else {
                msg(player, "<red>Chưa có HUD nào khả dụng để chỉnh sửa.</red>");
            }
            return;
        }

        if (action.equals("reset")) {
            String targetHud = args.length >= 3 ? args[2] : null;
            plugin.sessions().resetHudLayout(player, targetHud);
            msg(player, targetHud == null
                    ? "<green>Đã đặt lại vị trí & theme cho tất cả HUD về mặc định.</green>"
                    : "<green>Đã đặt lại vị trí & theme cho HUD</green> <aqua>" + targetHud + "</aqua>.");
            return;
        }

        if (args.length < 3) {
            msg(player, "<yellow>Cách dùng:</yellow> <white>/atui hud <editor|on|off|toggle|theme|move|reset|list> [hud_id] ...</white>");
            return;
        }
        String hudId = args[2];
        Optional<UiPage> opt = plugin.pageRegistry().get(hudId);
        if (opt.isEmpty() || opt.get().mode() != PageMode.HUD) {
            msg(player, "<red>Không tìm thấy HUD:</red> <white>" + hudId + "</white>");
            return;
        }
        UiPage hud = opt.get();

        switch (action) {
            case "on" -> {
                plugin.sessions().openPage(player, hud.id());
                msg(player, "<green>Đã bật HUD</green> <aqua>" + hud.id() + "</aqua>.");
            }
            case "off" -> {
                plugin.sessions().closeHud(player, hud.id());
                msg(player, "<yellow>Đã tắt HUD</yellow> <aqua>" + hud.id() + "</aqua>.");
            }
            case "toggle" -> {
                boolean nowOn = plugin.sessions().toggleHud(player, hud.id());
                msg(player, (nowOn ? "<green>Đã bật HUD</green> " : "<yellow>Đã tắt HUD</yellow> ") + "<aqua>" + hud.id() + "</aqua>.");
            }
            case "theme", "look" -> {
                if (args.length < 4) {
                    msg(player, "<gray>Theme khả dụng cho</gray> <aqua>" + hud.id() + "</aqua>: <yellow>"
                            + String.join(", ", hud.themeNames()) + "</yellow>");
                    return;
                }
                String theme = args[3].toLowerCase(Locale.ROOT);
                if (plugin.sessions().setHudTheme(player, hud.id(), theme)) {
                    msg(player, "<green>Đã đổi theme HUD</green> <aqua>" + hud.id() + "</aqua> <gray>sang</gray> <yellow>" + theme + "</yellow>.");
                } else {
                    msg(player, "<red>Theme không tồn tại.</red> <gray>Chọn một trong:</gray> <yellow>"
                            + String.join(", ", hud.themeNames()) + "</yellow>");
                }
            }
            case "move" -> {
                if (args.length < 5) {
                    msg(player, "<yellow>Cách dùng:</yellow> <white>/atui hud move <hud_id> <offsetX> <offsetY></white>");
                    return;
                }
                try {
                    int ox = Integer.parseInt(args[3]);
                    int oy = Integer.parseInt(args[4]);
                    plugin.sessions().setHudOffset(player, hud.id(), ox, oy);
                    var updated = plugin.sessions().getOrCreate(player).prefs().layoutFor(hud.id());
                    msg(player, "<green>Đã đặt vị trí HUD</green> <aqua>" + hud.id() + "</aqua> <gray>thành</gray> <white>("
                            + updated.offsetX() + ", " + updated.offsetY() + ")</white>.");
                } catch (NumberFormatException ex) {
                    msg(player, "<red>Offset X và Y phải là số nguyên (ví dụ: /atui hud move scoreboard -20 16).</red>");
                }
            }
            default -> msg(player, "<yellow>Cách dùng:</yellow> <white>/atui hud <editor|on|off|toggle|theme|move|reset|list> [hud_id]</white>");
        }
    }

    private void handleList(CommandSender sender) {
        if (!sender.hasPermission("atui.command.list")) {
            msg(sender, "<red>Bạn không có quyền sử dụng lệnh này.</red>");
            return;
        }
        var pages = plugin.pageRegistry().all();
        msg(sender, "<aqua>Đã tải " + pages.size() + " trang UI:</aqua>");
        for (UiPage p : pages) {
            String modeTag = p.mode() == PageMode.HUD ? "<green>[HUD]</green>" : "<light_purple>[SCREEN]</light_purple>";
            sender.sendMessage(MINI.deserialize("  " + modeTag + " <white>" + p.id() + "</white> <gray>("
                    + p.elements().size() + " elements, " + p.canvasWidth() + "x" + p.canvasHeight() + ")</gray>"));
        }
    }

    private void handlePack(CommandSender sender, String[] args) {
        if (!sender.hasPermission("atui.command.pack")) {
            msg(sender, "<red>Bạn không có quyền quản lý resource pack.</red>");
            return;
        }
        String action = args.length >= 2 ? args[1].toLowerCase(Locale.ROOT) : "info";
        switch (action) {
            case "rebuild" -> {
                msg(sender, "<gray>Đang đóng gói lại atUI Resource Pack...</gray>");
                plugin.rebuildPackAsync(true, built -> msg(sender,
                        "<green>Đóng gói thành công!</green> <gray>(" + (built.zipBytes().length / 1024)
                                + " KB, sha1=" + built.sha1Hex().substring(0, 10) + ") và đã gửi cho người chơi.</gray>"));
            }
            case "send" -> {
                if (args.length >= 3) {
                    Player target = Bukkit.getPlayerExact(args[2]);
                    if (target == null) {
                        msg(sender, "<red>Không tìm thấy người chơi:</red> <white>" + args[2] + "</white>");
                        return;
                    }
                    boolean ok = plugin.sendPack(target);
                    msg(sender, ok
                            ? "<green>Đã gửi resource pack cho</green> <white>" + target.getName() + "</white>."
                            : "<red>Chưa cấu hình URL phát resource pack (kiểm tra config.yml).</red>");
                } else {
                    int sent = 0;
                    for (Player p : Bukkit.getOnlinePlayers()) {
                        if (plugin.sendPack(p)) {
                            sent++;
                        }
                    }
                    msg(sender, "<green>Đã gửi resource pack cho " + sent + " người chơi đang online.</green>");
                }
            }
            case "sync" -> {
                if (!plugin.atUiConfig().velocity().enabled()) {
                    msg(sender, "<yellow>Đồng bộ Velocity đang tắt (velocity.enabled: false trong config.yml).</yellow>");
                    return;
                }
                msg(sender, "<gray>Đang đồng bộ pack lên Velocity proxy...</gray>");
                plugin.syncToVelocityAsync(ok -> msg(sender, ok
                        ? "<green>Đã đồng bộ pack lên Velocity proxy thành công!</green>"
                        : "<red>Không thể kết nối Velocity proxy (kiểm tra proxy-url & secret).</red>"));
            }
            case "plugins" -> {
                List<ExternalPackDetector.DetectedPack> detected = plugin.detectExternalPacks();
                if (detected.isEmpty()) {
                    msg(sender, "<gray>Không phát hiện pack ngoài nào (Nexo/ItemsAdder/Oraxen/CraftEngine hoặc merge-packs/*.zip).</gray>");
                    return;
                }
                msg(sender, "<aqua>Các nguồn Resource Pack phát hiện được (" + detected.size() + "):</aqua>");
                for (ExternalPackDetector.DetectedPack dp : detected) {
                    String st = dp.zipExists() ? "<green>[SẴN SÀNG]</green>" : "<yellow>[CHƯA CÓ ZIP]</yellow>";
                    sender.sendMessage(MINI.deserialize("  " + st + " <white>" + dp.source() + "</white> <gray>(" + dp.zipPath().getFileName() + ")</gray>"));
                }
            }
            case "check" -> {
                BuiltPack pack = plugin.currentPack();
                if (pack == null) {
                    msg(sender, "<red>Resource pack chưa được build.</red>");
                    return;
                }
                PackMerger.MergeReport report = pack.mergeReport();
                msg(sender, "<aqua>Báo cáo hợp nhất Resource Pack:</aqua>");
                sender.sendMessage(MINI.deserialize("  <gray>Chế độ Pack Merge:</gray> "
                        + (plugin.atUiConfig().packMerge().enabled() ? "<green>ĐANG BẬT</green>" : "<yellow>ĐANG TẮT</yellow>")));
                sender.sendMessage(MINI.deserialize("  <gray>Nguồn đã gộp:</gray> <white>"
                        + (report.mergedSources().isEmpty() ? "(không có)" : String.join(", ", report.mergedSources())) + "</white>"));
                sender.sendMessage(MINI.deserialize("  <gray>Số file gộp vào:</gray> <white>" + report.importedEntries()
                        + "</white> <gray>| JSON nối thông minh:</gray> <aqua>" + report.mergedJsonFiles() + "</aqua>"));
                if (!report.warnings().isEmpty()) {
                    sender.sendMessage(MINI.deserialize("  <yellow>Cảnh báo (" + report.warnings().size() + "):</yellow>"));
                    for (String w : report.warnings()) {
                        sender.sendMessage(MINI.deserialize("    <yellow>• " + w + "</yellow>"));
                    }
                }
            }
            default -> {
                BuiltPack pack = plugin.currentPack();
                if (pack == null) {
                    msg(sender, "<red>Resource pack chưa được build.</red>");
                    return;
                }
                String detectedHost = sender instanceof Player p ? dev.atui.pack.PackDistributor.extractVirtualHost(p) : null;
                String url = plugin.packHttpServer().buildDownloadUrl(plugin.atUiConfig().pack(), pack, detectedHost);
                msg(sender, "<aqua>Thông tin Resource Pack:</aqua>");
                sender.sendMessage(MINI.deserialize("  <gray>File:</gray> <white>" + pack.zipPath().getFileName()
                        + " (" + (pack.zipBytes().length / 1024) + " KB)</white>"));
                sender.sendMessage(MINI.deserialize("  <gray>SHA-1:</gray> <white>" + pack.sha1Hex() + "</white>"));
                sender.sendMessage(MINI.deserialize("  <gray>Glyphs:</gray> <white>" + pack.graphicGlyphs().size()
                        + " đồ họa, " + pack.fontAtlases().size() + " font atlas</white>"));
                sender.sendMessage(MINI.deserialize("  <gray>HTTP Self-Host:</gray> "
                        + (plugin.packHttpServer().isRunning() ? "<green>Đang chạy</green>" : "<yellow>Đang tắt</yellow>")));
                sender.sendMessage(MINI.deserialize("  <gray>URL tải:</gray> <white>" + (url != null ? url : "(chưa cấu hình)") + "</white>"));
            }
        }
    }

    private void handleScreen(CommandSender sender, String[] args) {
        if (!sender.hasPermission("atui.command.screen")) {
            msg(sender, "<red>Bạn không có quyền quản lý màn hình 3D.</red>");
            return;
        }
        String action = args.length >= 2 ? args[1].toLowerCase(Locale.ROOT) : "list";
        switch (action) {
            case "place" -> {
                if (!(sender instanceof Player player)) {
                    msg(sender, "<red>Lệnh đặt màn hình 3D chỉ dùng được trong game.</red>");
                    return;
                }
                if (args.length < 3) {
                    msg(sender, "<yellow>Cách dùng:</yellow> <white>/atui screen place <page_id> [scale] [theme]</white>");
                    return;
                }
                Optional<UiPage> pageOpt = plugin.pageRegistry().get(args[2]);
                if (pageOpt.isEmpty()) {
                    msg(sender, "<red>Không tìm thấy trang UI:</red> <white>" + args[2] + "</white>");
                    return;
                }
                float scale = 1.0f;
                if (args.length >= 4) {
                    try {
                        scale = Float.parseFloat(args[3].replace(',', '.'));
                    } catch (NumberFormatException ignored) {
                        msg(sender, "<red>Scale không hợp lệ (ví dụ: 0.5, 1.0, 2.0).</red>");
                        return;
                    }
                }
                String theme = args.length >= 5 ? args[4] : "default";
                WallFacing facing = WallFacing.facingPlayer(player.getLocation().getYaw());
                // Place 2 blocks in front of the player at eye level
                Location loc = player.getEyeLocation().clone()
                        .add(-facing.normalX() * 2.0, 0.0, -facing.normalZ() * 2.0);

                WorldScreen placed = plugin.worldScreens().placeScreen(pageOpt.get().id(), loc, facing, scale, theme);
                msg(player, "<green>Đã đặt màn hình 3D</green> <aqua>" + placed.id() + "</aqua> <gray>(trang "
                        + placed.pageId() + ", hướng " + placed.facing() + ", scale " + placed.scale() + ").</gray>");
            }
            case "remove", "delete" -> {
                if (args.length < 3) {
                    msg(sender, "<yellow>Cách dùng:</yellow> <white>/atui screen remove <screen_id></white>");
                    return;
                }
                if (plugin.worldScreens().removeScreen(args[2])) {
                    msg(sender, "<green>Đã gỡ màn hình 3D</green> <aqua>" + args[2] + "</aqua>.");
                } else {
                    msg(sender, "<red>Không tìm thấy màn hình 3D:</red> <white>" + args[2] + "</white>");
                }
            }
            case "reload" -> {
                plugin.worldScreens().reloadAll();
                msg(sender, "<green>Đã dựng lại " + plugin.worldScreens().all().size() + " màn hình 3D.</green>");
            }
            default -> {
                var all = plugin.worldScreens().all();
                if (all.isEmpty()) {
                    msg(sender, "<gray>Chưa có màn hình 3D nào được đặt. Dùng /atui screen place <page> [scale].</gray>");
                    return;
                }
                msg(sender, "<aqua>Danh sách màn hình 3D (" + all.size() + "):</aqua>");
                for (WorldScreen ws : all) {
                    sender.sendMessage(MINI.deserialize(String.format(Locale.US,
                            "  <white>%s</white> <gray>→ page:</gray> <aqua>%s</aqua> <gray>@ %s (%.1f, %.1f, %.1f) [%s, x%.2f]</gray>",
                            ws.id(), ws.pageId(), ws.worldName(), ws.x(), ws.y(), ws.z(), ws.facing(), ws.scale())));
                }
            }
        }
    }

    private void handleWaypoint(CommandSender sender, String[] args) {
        if (!(sender instanceof Player player)) {
            msg(sender, "<red>Lệnh waypoint chỉ dành cho người chơi trong game.</red>");
            return;
        }
        if (!player.hasPermission("atui.command.waypoint")) {
            msg(player, "<red>Bạn không có quyền sử dụng waypoints.</red>");
            return;
        }
        String action = args.length >= 2 ? args[1].toLowerCase(Locale.ROOT) : "list";
        switch (action) {
            case "add" -> {
                if (args.length < 3) {
                    msg(player, "<yellow>Cách dùng:</yellow> <white>/atui waypoint add <tên> [#màu] [server]</white>");
                    return;
                }
                String name = args[2];
                UiColor color = new UiColor(0xFFEF4444);
                boolean isServer = false;
                for (int i = 3; i < args.length; i++) {
                    if (args[i].equalsIgnoreCase("server")) {
                        isServer = true;
                    } else {
                        color = UiColor.parse(args[i], color);
                    }
                }
                if (isServer && !player.hasPermission("atui.command.waypoint.server")) {
                    msg(player, "<red>Bạn không có quyền tạo server waypoint.</red>");
                    return;
                }
                Location loc = player.getLocation();
                Waypoint wp = new Waypoint(name, loc.getWorld().getName(),
                        loc.getBlockX(), loc.getBlockY(), loc.getBlockZ(), color, isServer);
                if (isServer) {
                    plugin.addServerWaypoint(wp);
                    msg(player, "<green>Đã thêm server waypoint</green> <aqua>" + wp.name() + "</aqua> <gray>tại ("
                            + wp.x() + ", " + wp.y() + ", " + wp.z() + ").</gray>");
                } else {
                    plugin.addPersonalWaypoint(player, wp);
                    msg(player, "<green>Đã thêm waypoint cá nhân</green> <aqua>" + wp.name() + "</aqua> <gray>tại ("
                            + wp.x() + ", " + wp.y() + ", " + wp.z() + ").</gray>");
                }
            }
            case "remove", "delete" -> {
                if (args.length < 3) {
                    msg(player, "<yellow>Cách dùng:</yellow> <white>/atui waypoint remove <tên> [server]</white>");
                    return;
                }
                boolean isServer = args.length >= 4 && args[3].equalsIgnoreCase("server");
                if (isServer) {
                    if (!player.hasPermission("atui.command.waypoint.server")) {
                        msg(player, "<red>Bạn không có quyền xóa server waypoint.</red>");
                        return;
                    }
                    boolean ok = plugin.waypoints().removeServerWaypoint(args[2]);
                    msg(player, ok ? "<green>Đã xóa server waypoint</green> <aqua>" + args[2] + "</aqua>."
                            : "<red>Không tìm thấy server waypoint:</red> <white>" + args[2] + "</white>");
                } else {
                    boolean ok = plugin.waypoints().removePersonalWaypoint(player.getUniqueId(), args[2]);
                    plugin.minimapSampler().invalidatePlayer(player.getUniqueId());
                    msg(player, ok ? "<green>Đã xóa waypoint</green> <aqua>" + args[2] + "</aqua>."
                            : "<red>Không tìm thấy waypoint cá nhân:</red> <white>" + args[2] + "</white>");
                }
            }
            default -> {
                List<Waypoint> all = plugin.waypoints().listAllForPlayer(player.getUniqueId());
                if (all.isEmpty()) {
                    msg(player, "<gray>Chưa có waypoint nào. Dùng /atui waypoint add <tên> để đánh dấu vị trí hiện tại.</gray>");
                    return;
                }
                Location loc = player.getLocation();
                msg(player, "<aqua>Danh sách Waypoints (" + all.size() + "):</aqua>");
                for (Waypoint wp : all) {
                    String tag = wp.serverWide() ? "<gold>[SERVER]</gold>" : "<aqua>[CÁ NHÂN]</aqua>";
                    String dist = wp.worldName().equalsIgnoreCase(loc.getWorld().getName())
                            ? wp.distance2D(loc.getBlockX(), loc.getBlockZ()) + "m"
                            : wp.worldName();
                    player.sendMessage(MINI.deserialize("  " + tag + " <white>" + wp.name() + "</white> <gray>("
                            + wp.x() + ", " + wp.y() + ", " + wp.z() + " • " + dist + ")</gray>"));
                }
            }
        }
    }

    private void handleInvite(CommandSender sender, String[] args) {
        if (!(sender instanceof Player player)) {
            msg(sender, "<red>Lệnh mời phiên chung chỉ dành cho người chơi trong game.</red>");
            return;
        }
        if (!player.hasPermission("atui.command.invite")) {
            msg(player, "<red>Bạn không có quyền sử dụng lệnh mời.</red>");
            return;
        }
        if (args.length < 2) {
            msg(player, "<yellow>Cách dùng:</yellow> <white>/atui invite <page> <player></white> <gray>hoặc</gray> <white>/atui invite <accept|decline></white>");
            return;
        }
        String sub = args[1].toLowerCase(Locale.ROOT);
        if (sub.equals("accept")) {
            Optional<SharedSession> joinedOpt = plugin.sharedSessions().acceptInvite(player.getUniqueId(), player.getName());
            if (joinedOpt.isEmpty()) {
                msg(player, "<red>Không có lời mời nào đang chờ (hoặc đã hết hạn / đủ người chơi).</red>");
                return;
            }
            SharedSession shared = joinedOpt.get();
            boolean opened = plugin.sessions().openPage(player, shared.pageId(), true);
            if (!opened) {
                plugin.sharedSessions().leave(player.getUniqueId());
                msg(player, "<red>Không thể mở trang phiên chung:</red> <white>" + shared.pageId() + "</white>");
                return;
            }
            plugin.sessions().renderSharedSession(shared);
            plugin.sessions().broadcastSharedMessage(player,
                    MINI.deserialize(PREFIX + "<green>" + player.getName() + "</green> <gray>đã tham gia phiên</gray> <aqua>"
                            + shared.pageId() + "</aqua> <gray>(" + shared.size() + "/" + shared.maxPlayers() + ").</gray>"));
            return;
        }
        if (sub.equals("decline")) {
            Optional<SharedSessionManager.PendingInvite> declined = plugin.sharedSessions().declineInvite(player.getUniqueId());
            if (declined.isEmpty()) {
                msg(player, "<gray>Bạn không có lời mời nào đang chờ.</gray>");
                return;
            }
            msg(player, "<yellow>Đã từ chối lời mời từ</yellow> <white>" + declined.get().hostName() + "</white>.");
            Player host = Bukkit.getPlayer(declined.get().hostId());
            if (host != null && host.isOnline()) {
                msg(host, "<yellow>" + player.getName() + "</yellow> <gray>đã từ chối lời mời tham gia</gray> <aqua>"
                        + declined.get().pageId() + "</aqua>.");
            }
            return;
        }

        if (args.length < 3) {
            msg(player, "<yellow>Cách dùng:</yellow> <white>/atui invite <page> <player></white>");
            return;
        }
        Optional<UiPage> pageOpt = plugin.pageRegistry().get(args[1]);
        if (pageOpt.isEmpty()) {
            msg(player, "<red>Không tìm thấy trang UI:</red> <white>" + args[1] + "</white>");
            return;
        }
        UiPage page = pageOpt.get();
        if (page.mode() != PageMode.SCREEN || !page.shared()) {
            msg(player, "<red>Trang</red> <white>" + page.id() + "</white> <red>không hỗ trợ phiên nhiều người (cần mode: SCREEN và shared: true).</red>");
            return;
        }
        if (page.permission() != null && !page.permission().isBlank() && !player.hasPermission(page.permission())) {
            msg(player, "<red>Bạn không có quyền mở trang</red> <white>" + page.id() + "</white>.");
            return;
        }
        Player target = Bukkit.getPlayerExact(args[2]);
        if (target == null || !target.isOnline()) {
            msg(player, "<red>Không tìm thấy người chơi:</red> <white>" + args[2] + "</white>");
            return;
        }
        if (target.getUniqueId().equals(player.getUniqueId())) {
            msg(player, "<red>Bạn không thể tự mời chính mình.</red>");
            return;
        }

        plugin.sharedSessions().createInvite(player.getUniqueId(), player.getName(), target.getUniqueId(), page);
        plugin.sessions().openPage(player, page.id(), true);
        msg(player, "<green>Đã gửi lời mời</green> <aqua>" + page.id() + "</aqua> <gray>đến</gray> <white>" + target.getName() + "</white> <gray>(hiệu lực 60 giây).</gray>");

        target.sendMessage(MINI.deserialize(PREFIX + "<white>" + player.getName()
                + "</white> <gray>mời bạn tham gia</gray> <aqua>" + page.title() + "</aqua> <gray>(" + page.id() + ")</gray> "
                + "<click:run_command:'/atui invite accept'><hover:show_text:'<green>Bấm để tham gia ngay</green>'><green><bold>[Chấp nhận]</bold></green></hover></click> "
                + "<click:run_command:'/atui invite decline'><hover:show_text:'<red>Bấm để từ chối</red>'><red>[Từ chối]</red></hover></click>"));
    }

    private void handleFont(CommandSender sender, String[] args) {
        if (!sender.hasPermission("atui.command.font")) {
            msg(sender, "<red>Bạn không có quyền tải/quản lý font.</red>");
            return;
        }
        String action = args.length >= 2 ? args[1].toLowerCase(Locale.ROOT) : "list";
        if (action.equals("download") || action.equals("install")) {
            if (args.length < 3) {
                msg(sender, "<yellow>Cách dùng:</yellow> <white>/atui font download <preset></white> <gray>(xem danh sách bằng /atui font list)</gray>");
                return;
            }
            Optional<FontDownloader.FontPreset> presetOpt = FontDownloader.findPreset(args[2]);
            if (presetOpt.isEmpty()) {
                msg(sender, "<red>Không tìm thấy preset font:</red> <white>" + args[2] + "</white><gray>. Dùng /atui font list.</gray>");
                return;
            }
            FontDownloader.FontPreset preset = presetOpt.get();
            msg(sender, "<gray>Đang tải font</gray> <aqua>" + preset.displayName() + "</aqua> <gray>(" + preset.license() + ")...</gray>");
            Bukkit.getAsyncScheduler().runNow(plugin, task -> {
                FontDownloader.DownloadResult res = plugin.fontDownloader().downloadPreset(preset);
                Bukkit.getGlobalRegionScheduler().run(plugin, main -> {
                    if (res.ok()) {
                        msg(sender, "<green>" + res.message() + "</green> <gray>→ lưu tại</gray> <white>plugins/atUI/fonts/"
                                + preset.fileName() + "</white>");
                        msg(sender, "<gray>Đặt</gray> <white>font: " + preset.id() + "</white> <gray>trong trang YAML hoặc config.yml rồi chạy</gray> <aqua>/atui reload</aqua>.");
                    } else {
                        msg(sender, "<red>Tải font thất bại:</red> <white>" + res.message() + "</white>");
                    }
                });
            });
            return;
        }

        List<FontDownloader.FontPreset> presets = FontDownloader.presets();
        msg(sender, "<aqua>Kho Font Tiếng Việt mã nguồn mở (SIL OFL — tải theo nhu cầu):</aqua>");
        for (FontDownloader.FontPreset p : presets) {
            boolean installed = plugin.fontDownloader().isInstalled(p);
            String badge = installed ? "<green>[ĐÃ CÀI]</green>" : "<yellow>[CHƯA TẢI]</yellow>";
            sender.sendMessage(MINI.deserialize("  " + badge + " <white>" + p.id() + "</white> <gray>- "
                    + p.displayName() + ": " + p.description() + "</gray> "
                    + (installed ? "" : "<click:run_command:'/atui font download " + p.id()
                    + "'><hover:show_text:'<aqua>Bấm để tải font này</aqua>'><aqua>[Tải ngay]</aqua></hover></click>")));
        }
    }

    private void handleReload(CommandSender sender) {
        if (!sender.hasPermission("atui.command.reload")) {
            msg(sender, "<red>Bạn không có quyền reload plugin.</red>");
            return;
        }
        msg(sender, "<gray>Đang tải lại cấu hình, trang UI và resource pack...</gray>");
        plugin.reloadAllAsync(() -> msg(sender,
                "<green>Reload hoàn tất!</green> <gray>Đã nạp " + plugin.pageRegistry().size() + " trang UI.</gray>"));
    }

    private void handleEditor(CommandSender sender, String[] args) {
        if (!sender.hasPermission("atui.command.editor")) {
            msg(sender, "<red>Bạn không có quyền mở Web Visual Editor.</red>");
            return;
        }
        String action = args.length >= 2 ? args[1].toLowerCase(Locale.ROOT) : "open";
        switch (action) {
            case "revoke" -> {
                int revoked = plugin.editorTokens().revokeAll();
                msg(sender, "<yellow>Đã thu hồi " + revoked + " phiên Web Editor đang hoạt động.</yellow>");
            }
            case "status" -> {
                boolean enabled = plugin.atUiConfig().editor().enabled();
                boolean httpRunning = plugin.packHttpServer().isRunning();
                int active = plugin.editorTokens().activeCount();
                msg(sender, "<aqua>Trạng thái Web Editor:</aqua> "
                        + (enabled && httpRunning ? "<green>Sẵn sàng</green>" : "<red>Đang tắt</red>")
                        + " <gray>(phiên hoạt động: " + active + ", TTL: "
                        + plugin.atUiConfig().editor().tokenTtlMinutes() + " phút)</gray>");
            }
            default -> {
                if (!plugin.atUiConfig().editor().enabled()) {
                    msg(sender, "<red>Web Editor đang bị tắt trong config.yml (web-editor.enabled: false).</red>");
                    return;
                }
                if (!plugin.packHttpServer().isRunning()) {
                    msg(sender, "<red>HTTP self-host chưa chạy (bật resource-pack.self-host.enabled trong config.yml).</red>");
                    return;
                }
                String detectedHost = sender instanceof Player p ? dev.atui.pack.PackDistributor.extractVirtualHost(p) : null;
                String url = plugin.issueEditorUrl(sender.getName(), detectedHost);
                if (url == null) {
                    msg(sender, "<red>Không thể tạo đường dẫn Web Editor.</red>");
                    return;
                }
                int ttl = plugin.atUiConfig().editor().tokenTtlMinutes();
                msg(sender, "<green>Mở atUI Studio Web Editor</green> <gray>(hiệu lực " + ttl + " phút):</gray>");
                sender.sendMessage(MINI.deserialize(
                        "  <click:open_url:'" + url + "'><hover:show_text:'<aqua>Bấm để mở atUI Studio trên trình duyệt</aqua>'><aqua><underlined>"
                                + url + "</underlined></aqua></hover></click>"
                ));
            }
        }
    }

    private void handleSensitivity(CommandSender sender, String[] args) {
        if (!(sender instanceof Player player)) {
            msg(sender, "<red>Lệnh này chỉ dành cho người chơi.</red>");
            return;
        }
        if (!player.hasPermission("atui.command.sensitivity")) {
            msg(player, "<red>Bạn không có quyền chỉnh độ nhạy chuột.</red>");
            return;
        }
        if (args.length < 2) {
            double cur = plugin.sessions().getOrCreate(player).sensitivity();
            msg(player, "<gray>Độ nhạy hiện tại:</gray> <aqua>" + String.format(Locale.US, "%.2f", cur)
                    + "</aqua> <gray>(dùng /atui sensitivity <0.2-3.0>)</gray>");
            return;
        }
        try {
            double val = Double.parseDouble(args[1].replace(',', '.'));
            plugin.sessions().setSensitivity(player, val);
            double saved = plugin.sessions().getOrCreate(player).sensitivity();
            msg(player, "<green>Đã lưu độ nhạy con trỏ UI thành</green> <aqua>"
                    + String.format(Locale.US, "%.2f", saved) + "</aqua>.");
        } catch (NumberFormatException ex) {
            msg(player, "<red>Giá trị không hợp lệ. Nhập số từ 0.2 đến 3.0.</red>");
        }
    }

    private void handleEconomy(CommandSender sender, String[] args) {
        String action = args.length >= 2 ? args[1].toLowerCase(Locale.ROOT) : "balance";
        EconomyBridge eco = plugin.economy();
        String currency = plugin.atUiConfig().economy().currencyName();

        if (action.equals("balance") || action.equals("bal")) {
            Player target = args.length >= 3 ? Bukkit.getPlayerExact(args[2]) : (sender instanceof Player p ? p : null);
            if (target == null) {
                msg(sender, "<red>Hãy chỉ định người chơi trực tuyến: /atui eco balance <player></red>");
                return;
            }
            if (!target.equals(sender) && !sender.hasPermission("atui.command.eco")) {
                msg(sender, "<red>Bạn không có quyền xem số dư người khác.</red>");
                return;
            }
            double bal = eco.getBalance(target);
            msg(sender, "<gray>Số dư của</gray> <aqua>" + target.getName() + "</aqua> <gray>("
                    + eco.activeProviderName() + "):</gray> <gold><bold>"
                    + EconomyBridge.formatAmount(bal) + " " + currency + "</bold></gold>");
            return;
        }

        if (!sender.hasPermission("atui.command.eco")) {
            msg(sender, "<red>Bạn không có quyền quản lý tiền tệ (/atui eco).</red>");
            return;
        }
        if (args.length < 4) {
            msg(sender, "<yellow>Cách dùng:</yellow> <white>/atui eco <give|take|set> <player> <amount></white>");
            return;
        }
        Player target = Bukkit.getPlayerExact(args[2]);
        if (target == null) {
            msg(sender, "<red>Không tìm thấy người chơi:</red> <white>" + args[2] + "</white>");
            return;
        }
        double amount;
        try {
            amount = Double.parseDouble(args[3].replace(",", ""));
        } catch (NumberFormatException ex) {
            msg(sender, "<red>Số tiền không hợp lệ:</red> <white>" + args[3] + "</white>");
            return;
        }
        if (amount < 0.0) {
            msg(sender, "<red>Số tiền phải >= 0.</red>");
            return;
        }

        boolean ok = switch (action) {
            case "give", "add" -> eco.deposit(target, amount);
            case "take", "remove" -> eco.withdraw(target, amount);
            case "set" -> eco.setBalance(target, amount);
            default -> false;
        };
        if (ok) {
            double newBal = eco.getBalance(target);
            msg(sender, "<green>Đã cập nhật số dư của</green> <aqua>" + target.getName()
                    + "</aqua> <gray>→</gray> <gold>" + EconomyBridge.formatAmount(newBal) + " " + currency
                    + "</gold> <gray>(" + eco.activeProviderName() + ")</gray>.");
        } else {
            msg(sender, "<red>Giao dịch thất bại (số dư không đủ hoặc chưa bật nhà cung cấp tiền tệ).</red>");
        }
    }

    private void sendHelp(CommandSender sender) {
        msg(sender, "<aqua>Lệnh atUI (Paper 26.1–26.3 | Java 25):</aqua>");
        sender.sendMessage(MINI.deserialize("  <white>/atui open <page> [player]</white> <gray>- Mở HUD hoặc Screen UI</gray>"));
        sender.sendMessage(MINI.deserialize("  <white>/atui close [page] [player]</white> <gray>- Đóng Screen hoặc HUD</gray>"));
        sender.sendMessage(MINI.deserialize("  <white>/atui hud <editor|on|off|toggle|theme|move|reset|list> [id]</white> <gray>- Tùy chỉnh HUD cá nhân</gray>"));
        sender.sendMessage(MINI.deserialize("  <white>/atui sensitivity <0.2-3.0></white> <gray>- Chỉnh độ nhạy con trỏ chuột</gray>"));
        sender.sendMessage(MINI.deserialize("  <white>/atui list</white> <gray>- Xem danh sách trang đã nạp</gray>"));
        sender.sendMessage(MINI.deserialize("  <white>/atui pack <info|rebuild|send|check|plugins|sync></white> <gray>- Quản lý & gộp resource pack</gray>"));
        sender.sendMessage(MINI.deserialize("  <white>/atui screen <place|remove|list|reload></white> <gray>- Đặt màn hình 3D trên tường</gray>"));
        sender.sendMessage(MINI.deserialize("  <white>/atui waypoint <add|remove|list></white> <gray>- Đánh dấu điểm trên Live Minimap</gray>"));
        sender.sendMessage(MINI.deserialize("  <white>/atui invite <page> <player> | accept | decline</white> <gray>- Mời chơi UI nhiều người (Tic-Tac-Toe...)</gray>"));
        sender.sendMessage(MINI.deserialize("  <white>/atui font <list|download> [preset]</white> <gray>- Tải font Tiếng Việt OFL theo nhu cầu</gray>"));
        sender.sendMessage(MINI.deserialize("  <white>/atui eco <balance|give|take|set> [player] [amount]</white> <gray>- Quản lý số dư Vault / Ví atUI</gray>"));
        sender.sendMessage(MINI.deserialize("  <white>/atui editor [open|status|revoke]</white> <gray>- Mở Web Visual Editor tự host</gray>"));
        sender.sendMessage(MINI.deserialize("  <white>/atui reload</white> <gray>- Tải lại config, pages và pack</gray>"));
    }

    private static void msg(CommandSender sender, String body) {
        sender.sendMessage(MINI.deserialize(PREFIX + body));
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 1) {
            return filter(List.of("open", "close", "hud", "invite", "font", "eco", "waypoint", "screen", "editor", "list", "pack", "reload", "sensitivity", "help"), args[0]);
        }
        String sub = args[0].toLowerCase(Locale.ROOT);
        if (args.length == 2) {
            return switch (sub) {
                case "open", "close" -> filter(plugin.pageRegistry().all().stream().map(UiPage::id).toList(), args[1]);
                case "hud" -> filter(List.of("editor", "on", "off", "toggle", "theme", "move", "reset", "list"), args[1]);
                case "invite" -> {
                    List<String> opts = new ArrayList<>(List.of("accept", "decline"));
                    plugin.pageRegistry().all().stream()
                            .filter(p -> p.mode() == PageMode.SCREEN && p.shared())
                            .map(UiPage::id)
                            .forEach(opts::add);
                    yield filter(opts, args[1]);
                }
                case "font" -> filter(List.of("list", "download"), args[1]);
                case "eco", "economy" -> filter(List.of("balance", "give", "take", "set"), args[1]);
                case "waypoint", "wp" -> filter(List.of("add", "remove", "list"), args[1]);
                case "screen" -> filter(List.of("place", "remove", "list", "reload"), args[1]);
                case "editor" -> filter(List.of("open", "status", "revoke"), args[1]);
                case "pack" -> filter(List.of("info", "rebuild", "send", "check", "plugins", "sync"), args[1]);
                case "sensitivity", "sens" -> filter(List.of("0.5", "1.0", "1.5", "2.0"), args[1]);
                default -> List.of();
            };
        }
        if (args.length == 3) {
            return switch (sub) {
                case "open", "close" -> filter(onlineNames(), args[2]);
                case "invite" -> (!args[1].equalsIgnoreCase("accept") && !args[1].equalsIgnoreCase("decline"))
                        ? filter(onlineNames(), args[2])
                        : List.of();
                case "font" -> args[1].equalsIgnoreCase("download")
                        ? filter(FontDownloader.presets().stream().map(FontDownloader.FontPreset::id).toList(), args[2])
                        : List.of();
                case "hud" -> filter(plugin.pageRegistry().byMode(PageMode.HUD).stream().map(UiPage::id).toList(), args[2]);
                case "screen" -> switch (args[1].toLowerCase(Locale.ROOT)) {
                    case "place" -> filter(plugin.pageRegistry().all().stream().map(UiPage::id).toList(), args[2]);
                    case "remove", "delete" -> filter(plugin.worldScreens().all().stream().map(WorldScreen::id).toList(), args[2]);
                    default -> List.of();
                };
                case "pack" -> args[1].equalsIgnoreCase("send") ? filter(onlineNames(), args[2]) : List.of();
                case "eco", "economy" -> filter(onlineNames(), args[2]);
                default -> List.of();
            };
        }
        if (args.length == 4 && sub.equals("screen") && args[1].equalsIgnoreCase("place")) {
            return filter(List.of("0.5", "1.0", "1.5", "2.0"), args[3]);
        }
        if (args.length == 4 && sub.equals("hud") && (args[1].equalsIgnoreCase("theme") || args[1].equalsIgnoreCase("look"))) {
            return plugin.pageRegistry().get(args[2])
                    .map(hud -> filter(hud.themeNames(), args[3]))
                    .orElse(List.of());
        }
        return List.of();
    }

    private static List<String> onlineNames() {
        List<String> names = new ArrayList<>();
        for (Player p : Bukkit.getOnlinePlayers()) {
            names.add(p.getName());
        }
        return names;
    }

    private static List<String> filter(List<String> options, String prefix) {
        String lower = prefix.toLowerCase(Locale.ROOT);
        return options.stream().filter(s -> s.toLowerCase(Locale.ROOT).startsWith(lower)).toList();
    }
}
