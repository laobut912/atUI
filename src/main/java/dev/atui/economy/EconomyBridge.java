package dev.atui.economy;

import dev.atui.config.AtUiConfig;
import dev.atui.user.PlayerPrefs;
import dev.atui.user.PlayerPrefsStore;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;

import java.lang.reflect.Method;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.Locale;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.logging.Logger;

/**
 * Zero-hard-dependency economy bridge supporting:
 * <ol>
 *   <li><b>Vault / VaultUnlocked</b> ({@code net.milkbowl.vault.economy.Economy} via Bukkit ServicesManager)</li>
 *   <li><b>PlayerPoints</b> ({@code org.black_ixx.playerpoints.PlayerPoints} API via reflection)</li>
 *   <li><b>Built-in Persistent Wallet</b> stored in {@code userdata/<uuid>.yml} when Vault is not installed,
 *       so {@code glass_shop.yml} works 100% out-of-the-box on any fresh Paper server!</li>
 * </ol>
 */
public final class EconomyBridge {

    private final Logger logger;
    private final PlayerPrefsStore prefsStore;
    private final Supplier<AtUiConfig> configSupplier;

    private Object vaultProvider;
    private Method vaultGetBalance;
    private Method vaultHas;
    private Method vaultWithdraw;
    private Method vaultDeposit;
    private Method vaultRespSuccess;

    private Object playerPointsApi;
    private Method ppLook;
    private Method ppTake;
    private Method ppGive;

    public EconomyBridge(Logger logger, PlayerPrefsStore prefsStore, Supplier<AtUiConfig> configSupplier) {
        this.logger = logger;
        this.prefsStore = prefsStore;
        this.configSupplier = configSupplier;
        refreshHooks();
    }

    public void refreshHooks() {
        detectVault();
        detectPlayerPoints();
    }

    private void detectVault() {
        this.vaultProvider = null;
        try {
            if (Bukkit.getServer() == null) return;
            Class<?> econClass = Class.forName("net.milkbowl.vault.economy.Economy");
            var reg = Bukkit.getServicesManager().getRegistration(econClass);
            if (reg != null && reg.getProvider() != null) {
                Object prov = reg.getProvider();
                this.vaultGetBalance = econClass.getMethod("getBalance", OfflinePlayer.class);
                this.vaultHas = econClass.getMethod("has", OfflinePlayer.class, double.class);
                this.vaultWithdraw = econClass.getMethod("withdrawPlayer", OfflinePlayer.class, double.class);
                this.vaultDeposit = econClass.getMethod("depositPlayer", OfflinePlayer.class, double.class);
                Class<?> respClass = Class.forName("net.milkbowl.vault.economy.EconomyResponse");
                this.vaultRespSuccess = respClass.getMethod("transactionSuccess");
                this.vaultProvider = prov;
            }
        } catch (Throwable ignored) {
            this.vaultProvider = null;
        }
    }

    private void detectPlayerPoints() {
        this.playerPointsApi = null;
        try {
            if (Bukkit.getServer() == null) return;
            var plugin = Bukkit.getPluginManager().getPlugin("PlayerPoints");
            if (plugin == null || !plugin.isEnabled()) return;
            Method getApi = plugin.getClass().getMethod("getAPI");
            Object api = getApi.invoke(plugin);
            if (api != null) {
                this.ppLook = api.getClass().getMethod("look", UUID.class);
                this.ppTake = api.getClass().getMethod("take", UUID.class, int.class);
                this.ppGive = api.getClass().getMethod("give", UUID.class, int.class);
                this.playerPointsApi = api;
            }
        } catch (Throwable ignored) {
            this.playerPointsApi = null;
        }
    }

    public boolean hasVault() {
        if (vaultProvider == null) {
            detectVault();
        }
        return vaultProvider != null;
    }

    public boolean hasPlayerPoints() {
        if (playerPointsApi == null) {
            detectPlayerPoints();
        }
        return playerPointsApi != null;
    }

    public String activeProviderName() {
        if (hasVault()) {
            return "Vault";
        }
        AtUiConfig cfg = configSupplier.get();
        return (cfg != null && cfg.economy().fallbackWallet()) ? "atUI Wallet" : "None";
    }

    public double getBalance(OfflinePlayer player) {
        if (player == null) return 0.0;
        if (hasVault()) {
            try {
                Object res = vaultGetBalance.invoke(vaultProvider, player);
                if (res instanceof Number n) {
                    return Math.max(0.0, n.doubleValue());
                }
            } catch (Throwable ex) {
                logger.fine("Vault getBalance error: " + ex.getMessage());
            }
        }
        return getWalletBalance(player.getUniqueId());
    }

    public double getWalletBalance(UUID playerId) {
        if (playerId == null || prefsStore == null) return 0.0;
        AtUiConfig cfg = configSupplier.get();
        if (cfg != null && !cfg.economy().fallbackWallet()) {
            return 0.0;
        }
        double defSens = cfg != null ? cfg.cursor().defaultSensitivity() : 1.0;
        double startBal = cfg != null ? cfg.economy().startingBalance() : 2500.0;
        PlayerPrefs prefs = prefsStore.loadOrCreate(playerId, defSens);
        if (prefs.walletBalance() == null) {
            prefs.setWalletBalance(startBal);
            prefsStore.saveSync(prefs);
        }
        return prefs.walletBalance();
    }

    public boolean has(OfflinePlayer player, double amount) {
        if (amount <= 0.0) return true;
        if (player == null) return false;
        if (hasVault()) {
            try {
                Object res = vaultHas.invoke(vaultProvider, player, amount);
                if (res instanceof Boolean b) {
                    return b;
                }
            } catch (Throwable ignored) {
                // Fall through to getBalance comparison
            }
            return getBalance(player) >= amount - 1e-6;
        }
        return getWalletBalance(player.getUniqueId()) >= amount - 1e-6;
    }

    public boolean withdraw(OfflinePlayer player, double amount) {
        if (amount <= 0.0) return true;
        if (player == null) return false;
        if (hasVault()) {
            try {
                if (!has(player, amount)) {
                    return false;
                }
                Object resp = vaultWithdraw.invoke(vaultProvider, player, amount);
                if (resp != null && vaultRespSuccess != null) {
                    Object ok = vaultRespSuccess.invoke(resp);
                    return Boolean.TRUE.equals(ok);
                }
            } catch (Throwable ex) {
                logger.warning("Vault withdraw error: " + ex.getMessage());
                return false;
            }
        }
        return withdrawWallet(player.getUniqueId(), amount);
    }

    public synchronized boolean withdrawWallet(UUID playerId, double amount) {
        if (amount <= 0.0) return true;
        if (playerId == null || prefsStore == null) return false;
        AtUiConfig cfg = configSupplier.get();
        if (cfg != null && !cfg.economy().fallbackWallet()) {
            return false;
        }
        double cur = getWalletBalance(playerId);
        if (cur + 1e-6 < amount) {
            return false;
        }
        PlayerPrefs prefs = prefsStore.loadOrCreate(playerId, cfg != null ? cfg.cursor().defaultSensitivity() : 1.0);
        prefs.setWalletBalance(Math.max(0.0, cur - amount));
        prefsStore.saveSync(prefs);
        return true;
    }

    public boolean deposit(OfflinePlayer player, double amount) {
        if (amount <= 0.0) return true;
        if (player == null) return false;
        if (hasVault()) {
            try {
                Object resp = vaultDeposit.invoke(vaultProvider, player, amount);
                if (resp != null && vaultRespSuccess != null) {
                    Object ok = vaultRespSuccess.invoke(resp);
                    return Boolean.TRUE.equals(ok);
                }
            } catch (Throwable ex) {
                logger.warning("Vault deposit error: " + ex.getMessage());
                return false;
            }
        }
        return depositWallet(player.getUniqueId(), amount);
    }

    public synchronized boolean depositWallet(UUID playerId, double amount) {
        if (amount <= 0.0) return true;
        if (playerId == null || prefsStore == null) return false;
        AtUiConfig cfg = configSupplier.get();
        if (cfg != null && !cfg.economy().fallbackWallet()) {
            return false;
        }
        double cur = getWalletBalance(playerId);
        PlayerPrefs prefs = prefsStore.loadOrCreate(playerId, cfg != null ? cfg.cursor().defaultSensitivity() : 1.0);
        prefs.setWalletBalance(cur + amount);
        prefsStore.saveSync(prefs);
        return true;
    }

    public synchronized boolean setBalance(OfflinePlayer player, double targetBalance) {
        if (player == null) return false;
        double clamped = Math.max(0.0, targetBalance);
        if (hasVault()) {
            double cur = getBalance(player);
            if (Math.abs(clamped - cur) < 1e-6) return true;
            return clamped > cur ? deposit(player, clamped - cur) : withdraw(player, cur - clamped);
        }
        return setWalletBalance(player.getUniqueId(), clamped);
    }

    public synchronized boolean setWalletBalance(UUID playerId, double targetBalance) {
        if (playerId == null || prefsStore == null) return false;
        AtUiConfig cfg = configSupplier.get();
        PlayerPrefs prefs = prefsStore.loadOrCreate(playerId, cfg != null ? cfg.cursor().defaultSensitivity() : 1.0);
        prefs.setWalletBalance(Math.max(0.0, targetBalance));
        prefsStore.saveSync(prefs);
        return true;
    }

    public int getPoints(UUID playerId) {
        if (playerId == null || !hasPlayerPoints()) return 0;
        try {
            Object res = ppLook.invoke(playerPointsApi, playerId);
            return res instanceof Number n ? Math.max(0, n.intValue()) : 0;
        } catch (Throwable ignored) {
            return 0;
        }
    }

    public boolean takePoints(UUID playerId, int points) {
        if (points <= 0) return true;
        if (playerId == null || !hasPlayerPoints()) return false;
        try {
            if (getPoints(playerId) < points) return false;
            Object res = ppTake.invoke(playerPointsApi, playerId, points);
            return Boolean.TRUE.equals(res);
        } catch (Throwable ignored) {
            return false;
        }
    }

    public boolean givePoints(UUID playerId, int points) {
        if (points <= 0) return true;
        if (playerId == null || !hasPlayerPoints()) return false;
        try {
            Object res = ppGive.invoke(playerPointsApi, playerId, points);
            return Boolean.TRUE.equals(res);
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static String formatAmount(double amount) {
        DecimalFormatSymbols sym = DecimalFormatSymbols.getInstance(Locale.US);
        if (Math.abs(amount - Math.rint(amount)) < 0.005) {
            return new DecimalFormat("#,##0", sym).format(Math.rint(amount));
        }
        return new DecimalFormat("#,##0.#", sym).format(amount);
    }

    public static String formatRawNumber(double amount) {
        if (Math.abs(amount - Math.rint(amount)) < 0.005) {
            return String.valueOf(Math.round(amount));
        }
        return String.format(Locale.US, "%.2f", amount);
    }
}
