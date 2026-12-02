package dev.atui.api;

import dev.atui.map.Waypoint;
import dev.atui.model.UiPage;
import dev.atui.session.SharedSession;
import dev.atui.world.WallFacing;
import dev.atui.world.WorldScreen;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Player;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;

/**
 * Public Developer API for third-party plugins integrating with atUI.
 * Obtain an instance via {@link #get()} or Bukkit's {@link org.bukkit.plugin.ServicesManager}.
 */
public interface AtUiApi {

    static Optional<AtUiApi> get() {
        return Optional.ofNullable(Bukkit.getServicesManager().load(AtUiApi.class));
    }

    boolean openPage(Player player, String pageId);

    boolean closeScreen(Player player);

    boolean closeHud(Player player, String pageId);

    boolean toggleHud(Player player, String pageId);

    boolean openHudEditor(Player player, String optionalHudId);

    boolean setHudTheme(Player player, String hudId, String theme);

    boolean setHudOffset(Player player, String hudId, int offsetX, int offsetY);

    void resetHudLayout(Player player, String optionalHudId);

    void setVariable(Player player, String key, String value);

    void promptTextInput(Player player, String title, String label, String initialValue, Consumer<String> onSubmit);

    void promptConfirm(Player player, String title, String content, String yesLabel, String noLabel, Runnable onConfirm);

    Optional<UiPage> getPage(String pageId);

    Collection<UiPage> getPages();

    void registerPage(UiPage page);

    void registerActionHandler(String tag, UiActionHandler handler);

    void unregisterActionHandler(String tag);

    void registerPlaceholderProvider(String prefix, UiPlaceholderProvider provider);

    void unregisterPlaceholderProvider(String prefix);

    void rebuildPackAsync(boolean resendToOnlinePlayers);

    boolean sendPack(Player player);

    WorldScreen placeWorldScreen(String pageId, Location center, WallFacing facing, float scale, String theme);

    boolean removeWorldScreen(String screenId);

    Collection<WorldScreen> getWorldScreens();

    void addPersonalWaypoint(Player player, Waypoint waypoint);

    void addServerWaypoint(Waypoint waypoint);

    List<Waypoint> getWaypoints(Player player);

    Optional<SharedSession> getSharedSession(Player player);

    boolean isBedrockPlayer(Player player);
}
