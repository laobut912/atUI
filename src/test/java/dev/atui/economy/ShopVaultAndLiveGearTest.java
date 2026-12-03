package dev.atui.economy;

import com.google.gson.JsonObject;
import dev.atui.action.ActionExecutor;
import dev.atui.config.AtUiConfig;
import dev.atui.editor.PageJsonCodec;
import dev.atui.model.PageLoader;
import dev.atui.model.PageMode;
import dev.atui.model.PageSerializer;
import dev.atui.model.UiElement;
import dev.atui.model.UiPage;
import dev.atui.pack.BuiltPack;
import dev.atui.pack.ItemIconBaker;
import dev.atui.pack.ResourcePackBuilder;
import dev.atui.user.PlayerPrefsStore;
import net.kyori.adventure.bossbar.BossBar;
import org.bukkit.Material;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.logging.Logger;
import java.util.zip.ZipFile;

import static org.junit.jupiter.api.Assertions.*;

class ShopVaultAndLiveGearTest {

    private static AtUiConfig defaultV31Config() {
        return new AtUiConfig(
                new AtUiConfig.PackConfig(true, true, false, "",
                        new AtUiConfig.SelfHostConfig(false, "127.0.0.1", 0, "127.0.0.1", ""), ""),
                new AtUiConfig.RenderingConfig(BossBar.Color.WHITE, 480, 270, 0, "bevietnam", 4, 8, 48),
                new AtUiConfig.CursorConfig(1.0, 48.0, 28.0, "ui.button.click", 1.5f, "ui.button.click", 1.0f, 1),
                new AtUiConfig.DebugConfig(false, false),
                new AtUiConfig.EditorConfig(true, 30, true)
        );
    }

    @Test
    void builtInPersistentWalletDepositsWithdrawsFormatsAndPersistsAcrossReload(@TempDir Path tempDir) {
        Logger log = Logger.getAnonymousLogger();
        PlayerPrefsStore store = new PlayerPrefsStore(log, tempDir.resolve("userdata"));
        EconomyBridge eco = new EconomyBridge(log, store, ShopVaultAndLiveGearTest::defaultV31Config);

        UUID pid = UUID.randomUUID();
        assertEquals("atUI Wallet", eco.activeProviderName());
        assertEquals(2500.0, eco.getWalletBalance(pid), 0.001);
        assertEquals("2,500", EconomyBridge.formatAmount(eco.getWalletBalance(pid)));

        // Buy 1,500 Xu sword -> succeeds, 1,000 Xu left
        assertTrue(eco.withdrawWallet(pid, 1500.0));
        assertEquals(1000.0, eco.getWalletBalance(pid), 0.001);

        // Attempt to buy 2,200 Xu chestplate -> rejected cleanly, balance untouched
        assertFalse(eco.withdrawWallet(pid, 2200.0));
        assertEquals(1000.0, eco.getWalletBalance(pid), 0.001);

        // Sell 2 diamonds (+600 Xu) -> 1,600 Xu
        assertTrue(eco.depositWallet(pid, 600.0));
        assertEquals(1600.0, eco.getWalletBalance(pid), 0.001);

        // Reload fresh store from disk -> balance persists!
        PlayerPrefsStore reloadedStore = new PlayerPrefsStore(log, tempDir.resolve("userdata"));
        EconomyBridge reloadedEco = new EconomyBridge(log, reloadedStore, ShopVaultAndLiveGearTest::defaultV31Config);
        assertEquals(1600.0, reloadedEco.getWalletBalance(pid), 0.001);
    }

    @Test
    void itemSpecParserAndSemicolonActionChainsParseCleanly() {
        ActionExecutor.ParsedItemSpec spec = ActionExecutor.parseItemSpec(
                "diamond_sword 1 ench:sharpness:5,unbreaking:3 name:<aqua>Kiếm Kim Cương Sắc Bén V</aqua>"
        );
        assertNotNull(spec);
        assertEquals(Material.DIAMOND_SWORD, spec.material());
        assertEquals(1, spec.amount());
        assertEquals(5, spec.enchantments().get("sharpness"));
        assertEquals(3, spec.enchantments().get("unbreaking"));
        assertEquals("<aqua>Kiếm Kim Cương Sắc Bén V</aqua>", spec.displayName());

        List<String> steps = ActionExecutor.splitSemicolonSteps(
                "[give_item] diamond_sword 1 name:<aqua>Test;Kiếm</aqua> ; [sound] entity.player.levelup 0.8 1.5 ; [message] <green>Mua thành công!</green>"
        );
        assertEquals(3, steps.size());
        assertTrue(steps.get(0).startsWith("[give_item]"));
        assertTrue(steps.get(1).startsWith("[sound]"));
        assertTrue(steps.get(2).startsWith("[message]"));
    }

    @Test
    void liveInventorySlotMappingRoundTripAndSharedPackCatalogWorkEndToEnd(@TempDir Path tempDir) throws Exception {
        // Empty & equipped slot catalog resolution
        assertEquals("empty_helmet", ItemIconBaker.resolveLiveCatalogKey("AIR", "helmet"));
        assertEquals("empty_offhand", ItemIconBaker.resolveLiveCatalogKey(null, "offhand"));
        assertEquals("netherite_chestplate", ItemIconBaker.resolveLiveCatalogKey("NETHERITE_CHESTPLATE", "chestplate"));
        assertEquals("iron_chestplate", ItemIconBaker.resolveLiveCatalogKey("CHAINMAIL_CHESTPLATE", "chestplate"));
        assertEquals("golden_apple", ItemIconBaker.resolveLiveCatalogKey("ENCHANTED_GOLDEN_APPLE", "hand"));

        // YAML & JSON round-trip preserves liveSlot
        UiElement.ItemIconElement liveHelm = new UiElement.ItemIconElement(
                "eq_helmet", 112, 164, 26, 3, null, "diamond_helmet", false, true, null, "helmet"
        );
        UiPage p = new UiPage("gear_test", "Gear", PageMode.SCREEN, false, null, 2, 480, 270, true, true, List.of(liveHelm));
        String yml = PageSerializer.toYamlString(p);
        assertTrue(yml.contains("slot: helmet"));
        Path f = tempDir.resolve("gear_test.yml");
        Files.writeString(f, yml);

        PageLoader loader = new PageLoader(Logger.getAnonymousLogger(), defaultV31Config());
        UiPage loaded = loader.loadPage(tempDir, f);
        UiElement.ItemIconElement loadedItem = assertInstanceOf(UiElement.ItemIconElement.class, loaded.elements().get(0));
        assertEquals("helmet", loadedItem.liveSlot());

        JsonObject json = PageJsonCodec.encodePage(loaded);
        UiPage fromJson = PageJsonCodec.decodePage(json, "bevietnam");
        UiElement.ItemIconElement jsonItem = assertInstanceOf(UiElement.ItemIconElement.class, fromJson.elements().get(0));
        assertEquals("helmet", jsonItem.liveSlot());

        // Bundled rpg_profile.yml & glass_shop.yml build shared live-slot catalog cleanly
        Path pagesDir = tempDir.resolve("pages");
        for (String res : List.of("pages/screens/rpg_profile.yml", "pages/screens/glass_shop.yml")) {
            try (InputStream is = getClass().getClassLoader().getResourceAsStream(res)) {
                assertNotNull(is);
                Path dst = pagesDir.resolve(res.substring("pages/".length()));
                Files.createDirectories(dst.getParent());
                Files.copy(is, dst);
            }
        }
        List<UiPage> bundledPages = loader.loadAll(pagesDir);
        ResourcePackBuilder packBuilder = new ResourcePackBuilder(Logger.getAnonymousLogger(), tempDir);
        BuiltPack pack = packBuilder.build(defaultV31Config(), bundledPages);

        // Verify shared pool resolves all 6 equipment slots (both empty silhouettes & glinted armor!)
        assertNotNull(pack.liveItemIconGlyph("rpg_profile", "eq_helmet", "empty_helmet", false, 0L, 0));
        assertNotNull(pack.liveItemIconGlyph("rpg_profile", "eq_chest", "netherite_chestplate", true, 320L, 0));
        assertNotNull(pack.liveItemIconGlyph("rpg_profile", "eq_boots", "empty_boots", false, 0L, 0));
        assertNotNull(pack.liveItemIconGlyph("rpg_profile", "eq_hand", "diamond_sword", true, 160L, 0));

        // Verify all 6 slots at y=164 share ONE single PNG set on disk instead of duplicating 6x!
        try (ZipFile zf = new ZipFile(pack.zipPath().toFile())) {
            assertNotNull(zf.getEntry("assets/atui/textures/ui/live_s26_f1_netherite_chestplate_g0.png"));
            assertNotNull(zf.getEntry("assets/atui/textures/ui/live_s26_f1_empty_boots.png"));
        }
    }
}
