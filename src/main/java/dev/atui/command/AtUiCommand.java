package dev.atui.command;

import dev.atui.AtUiPlugin;
import dev.atui.model.PageMode;
import dev.atui.model.UiPage;
import dev.atui.pack.BuiltPack;
import dev.atui.session.PlayerUiSession;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.Bukkit;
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
            default -> {
                BuiltPack pack = plugin.currentPack();
                if (pack == null) {
                    msg(sender, "<red>Resource pack chưa được build.</red>");
                    return;
                }
                String url = plugin.packHttpServer().buildDownloadUrl(plugin.atUiConfig().pack(), pack);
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
                String url = plugin.issueEditorUrl(sender.getName());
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

    private void sendHelp(CommandSender sender) {
        msg(sender, "<aqua>Lệnh atUI (Paper 26.1–26.3 | Java 25):</aqua>");
        sender.sendMessage(MINI.deserialize("  <white>/atui open <page> [player]</white> <gray>- Mở HUD hoặc Screen UI</gray>"));
        sender.sendMessage(MINI.deserialize("  <white>/atui close [page] [player]</white> <gray>- Đóng Screen hoặc HUD</gray>"));
        sender.sendMessage(MINI.deserialize("  <white>/atui hud <editor|on|off|toggle|theme|move|reset|list> [id]</white> <gray>- Tùy chỉnh HUD cá nhân</gray>"));
        sender.sendMessage(MINI.deserialize("  <white>/atui sensitivity <0.2-3.0></white> <gray>- Chỉnh độ nhạy con trỏ chuột</gray>"));
        sender.sendMessage(MINI.deserialize("  <white>/atui list</white> <gray>- Xem danh sách trang đã nạp</gray>"));
        sender.sendMessage(MINI.deserialize("  <white>/atui pack <info|rebuild|send></white> <gray>- Quản lý resource pack</gray>"));
        sender.sendMessage(MINI.deserialize("  <white>/atui editor [open|status|revoke]</white> <gray>- Mở Web Visual Editor tự host</gray>"));
        sender.sendMessage(MINI.deserialize("  <white>/atui reload</white> <gray>- Tải lại config, pages và pack</gray>"));
    }

    private static void msg(CommandSender sender, String body) {
        sender.sendMessage(MINI.deserialize(PREFIX + body));
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 1) {
            return filter(List.of("open", "close", "hud", "editor", "list", "pack", "reload", "sensitivity", "help"), args[0]);
        }
        String sub = args[0].toLowerCase(Locale.ROOT);
        if (args.length == 2) {
            return switch (sub) {
                case "open", "close" -> filter(plugin.pageRegistry().all().stream().map(UiPage::id).toList(), args[1]);
                case "hud" -> filter(List.of("editor", "on", "off", "toggle", "theme", "move", "reset", "list"), args[1]);
                case "editor" -> filter(List.of("open", "status", "revoke"), args[1]);
                case "pack" -> filter(List.of("info", "rebuild", "send"), args[1]);
                case "sensitivity", "sens" -> filter(List.of("0.5", "1.0", "1.5", "2.0"), args[1]);
                default -> List.of();
            };
        }
        if (args.length == 3) {
            return switch (sub) {
                case "open", "close" -> filter(onlineNames(), args[2]);
                case "hud" -> filter(plugin.pageRegistry().byMode(PageMode.HUD).stream().map(UiPage::id).toList(), args[2]);
                case "pack" -> args[1].equalsIgnoreCase("send") ? filter(onlineNames(), args[2]) : List.of();
                default -> List.of();
            };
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
