package kyoeconomy.api;

import kyoeconomy.KyoEconomy;
import kyoeconomy.audit.KyoEconomyAuditLog;
import kyoeconomy.data.KyoEconomyState;
import kyoeconomy.lang.KyoLang;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.UUID;

/**
 * API chính thức của KyoEconomy dành cho các Mod trong hệ sinh thái Kyo Series và Addon bên ngoài.
 * Quy ước chuẩn: 1 Xu = 1,000 Hào (lưu trữ số nguyên long tại Backend).
 * Lưu ý: Luôn giữ nguyên chữ ký các phương thức public hiện có để đảm bảo tương thích ngược.
 */
public class KyoEconomyAPI {

    public static final long HAO_PER_XU = 1000L;
    private static final long OVERFLOW_SENTINEL = -1L;

    // ==========================================
    // 1. NHÓM GIAO DỊCH THEO ĐƠN VỊ XU (THẬP PHÂN)
    // ==========================================

    public static double getBalanceInXu(MinecraftServer server, UUID uuid) {
        if (server == null || uuid == null) return 0.0;
        return getBalanceInHao(server, uuid) / (double) HAO_PER_XU;
    }

    public static void addMoneyInXu(MinecraftServer server, UUID uuid, double amountInXu) {
        if (server == null || uuid == null) return;
        if (!Double.isFinite(amountInXu)) {
            KyoEconomyAuditLog.logRejected("API_ADD_XU", uuid, "non_finite=" + amountInXu);
            return;
        }
        if (amountInXu <= 0.0) return;

        long haoToAdd = tryXuToHao(amountInXu);
        if (haoToAdd == OVERFLOW_SENTINEL) {
            KyoEconomy.LOGGER.warn("[KyoEconomyAPI] Từ chối addMoneyInXu bị tràn số long: uuid={}, amount={}", uuid, amountInXu);
            KyoEconomyAuditLog.logRejected("API_ADD_XU", uuid, "overflow=" + amountInXu);
            return;
        }
        if (haoToAdd <= 0L) return;
        addMoneyInHao(server, uuid, haoToAdd);
    }

    public static boolean removeMoneyInXu(MinecraftServer server, UUID uuid, double amountInXu) {
        if (server == null || uuid == null) return false;
        if (!Double.isFinite(amountInXu)) {
            KyoEconomyAuditLog.logRejected("API_REMOVE_XU", uuid, "non_finite=" + amountInXu);
            return false;
        }
        if (amountInXu <= 0.0) return false;

        long haoToRemove = tryXuToHao(amountInXu);
        if (haoToRemove == OVERFLOW_SENTINEL) {
            KyoEconomy.LOGGER.warn("[KyoEconomyAPI] Từ chối removeMoneyInXu bị tràn số long: uuid={}, amount={}", uuid, amountInXu);
            KyoEconomyAuditLog.logRejected("API_REMOVE_XU", uuid, "overflow=" + amountInXu);
            return false;
        }
        if (haoToRemove <= 0L) return false;
        return removeMoneyInHao(server, uuid, haoToRemove);
    }

    public static boolean hasEnoughInXu(MinecraftServer server, UUID uuid, double amountInXu) {
        if (server == null || uuid == null || !Double.isFinite(amountInXu)) return false;
        if (amountInXu <= 0.0) return true;

        long haoNeeded = tryXuToHao(amountInXu);
        if (haoNeeded == OVERFLOW_SENTINEL) {
            return false;
        }
        return hasEnoughInHao(server, uuid, haoNeeded);
    }

    public static boolean setBalanceInXu(MinecraftServer server, UUID uuid, double amountInXu) {
        if (server == null || uuid == null) return false;
        if (!Double.isFinite(amountInXu)) {
            KyoEconomyAuditLog.logRejected("API_SET_XU", uuid, "non_finite=" + amountInXu);
            return false;
        }
        if (amountInXu < 0.0) return false;
        if (amountInXu == 0.0) return setBalanceInHao(server, uuid, 0L);

        long haoValue = tryXuToHao(amountInXu);
        if (haoValue == OVERFLOW_SENTINEL) {
            KyoEconomy.LOGGER.warn("[KyoEconomyAPI] Từ chối setBalanceInXu bị tràn số long: uuid={}, amount={}", uuid, amountInXu);
            KyoEconomyAuditLog.logRejected("API_SET_XU", uuid, "overflow=" + amountInXu);
            return false;
        }
        return setBalanceInHao(server, uuid, haoValue);
    }

    public static boolean transferInXu(MinecraftServer server, UUID fromUuid, UUID toUuid, double amountInXu) {
        if (server == null || fromUuid == null || toUuid == null) return false;
        if (!Double.isFinite(amountInXu)) {
            KyoEconomyAuditLog.logRejected("API_TRANSFER_XU", fromUuid, "to=" + toUuid + " non_finite=" + amountInXu);
            return false;
        }
        if (amountInXu <= 0.0) return false;

        long haoAmount = tryXuToHao(amountInXu);
        if (haoAmount == OVERFLOW_SENTINEL) {
            KyoEconomy.LOGGER.warn("[KyoEconomyAPI] Từ chối transferInXu bị tràn số long: from={}, to={}, amount={}", fromUuid, toUuid, amountInXu);
            KyoEconomyAuditLog.logRejected("API_TRANSFER_XU", fromUuid, "to=" + toUuid + " overflow=" + amountInXu);
            return false;
        }
        if (haoAmount <= 0L) return false;
        return transferInHao(server, fromUuid, toUuid, haoAmount);
    }

    // ==========================================
    // 2. NHÓM GIAO DỊCH THEO ĐƠN VỊ HÀO (SỐ NGUYÊN)
    // ==========================================

    public static long getBalanceInHao(MinecraftServer server, UUID uuid) {
        if (server == null || uuid == null) return 0L;
        KyoEconomyState state = KyoEconomyState.getServerState(server);
        return state.getBalance(uuid);
    }

    public static void addMoneyInHao(MinecraftServer server, UUID uuid, long amountInHao) {
        if (server == null || uuid == null || amountInHao <= 0L) return;
        KyoEconomyState state = KyoEconomyState.getServerState(server);
        long before = Math.max(0L, state.getBalance(uuid));
        long safeAdd = (Long.MAX_VALUE - before < amountInHao) ? (Long.MAX_VALUE - before) : amountInHao;
        if (safeAdd > 0L) {
            state.addBalance(uuid, safeAdd);
            long after = state.getBalance(uuid);
            String note = (safeAdd < amountInHao) ? "clamped_max_requested=" + amountInHao : "";
            KyoEconomyAuditLog.logMoney("API_ADD", uuid, resolveOnlineName(server, uuid), safeAdd, before, after, note);
        } else {
            KyoEconomyAuditLog.logRejected("API_ADD_AT_MAX", uuid, "requested=" + amountInHao);
        }
    }

    public static boolean removeMoneyInHao(MinecraftServer server, UUID uuid, long amountInHao) {
        if (server == null || uuid == null || amountInHao <= 0L) return false;
        KyoEconomyState state = KyoEconomyState.getServerState(server);
        long before = state.getBalance(uuid);
        boolean removed = state.removeBalance(uuid, amountInHao);
        if (removed) {
            long after = state.getBalance(uuid);
            KyoEconomyAuditLog.logMoney("API_REMOVE", uuid, resolveOnlineName(server, uuid), -amountInHao, before, after, "");
        }
        return removed;
    }

    public static boolean hasEnoughInHao(MinecraftServer server, UUID uuid, long amountInHao) {
        if (server == null || uuid == null) return false;
        if (amountInHao <= 0L) return true;
        return getBalanceInHao(server, uuid) >= amountInHao;
    }

    public static boolean setBalanceInHao(MinecraftServer server, UUID uuid, long amountInHao) {
        if (server == null || uuid == null || amountInHao < 0L) return false;
        KyoEconomyState state = KyoEconomyState.getServerState(server);
        long before = state.getBalance(uuid);
        state.setBalance(uuid, amountInHao);
        long safeDelta = amountInHao - Math.max(0L, before);
        KyoEconomyAuditLog.logMoney("API_SET", uuid, resolveOnlineName(server, uuid), safeDelta, before, amountInHao, "");
        return true;
    }

    /**
     * Chuyển tiền nguyên tử giữa 2 người chơi (tự chặn tự chuyển và chặn mất tiền khi ví người nhận chạm trần).
     */
    public static boolean transferInHao(MinecraftServer server, UUID fromUuid, UUID toUuid, long amountInHao) {
        if (server == null || fromUuid == null || toUuid == null || amountInHao <= 0L) return false;
        if (fromUuid.equals(toUuid)) return false;

        KyoEconomyState state = KyoEconomyState.getServerState(server);
        long senderBefore = Math.max(0L, state.getBalance(fromUuid));
        if (senderBefore < amountInHao) {
            return false;
        }
        long receiverBefore = Math.max(0L, state.getBalance(toUuid));
        if (Long.MAX_VALUE - receiverBefore < amountInHao) {
            KyoEconomyAuditLog.logRejected(
                    "API_TRANSFER_OVERFLOW", toUuid,
                    "from=" + fromUuid + " amountHao=" + amountInHao + " receiverBal=" + receiverBefore
            );
            return false;
        }

        if (state.removeBalance(fromUuid, amountInHao)) {
            state.addBalance(toUuid, amountInHao);
            long senderAfter = state.getBalance(fromUuid);
            long receiverAfter = state.getBalance(toUuid);
            KyoEconomyAuditLog.logTransfer(
                    "API_TRANSFER",
                    fromUuid, resolveOnlineName(server, fromUuid), senderBefore, senderAfter,
                    toUuid, resolveOnlineName(server, toUuid), receiverBefore, receiverAfter,
                    amountInHao
            );
            return true;
        }
        return false;
    }

    // ==========================================
    // 3. TIỆN ÍCH QUY ĐỔI & ĐỊNH DẠNG ĐA NGÔN NGỮ
    // ==========================================

    private static long tryXuToHao(double amountInXu) {
        if (!Double.isFinite(amountInXu)) return OVERFLOW_SENTINEL;
        if (amountInXu <= 0.0) return 0L;
        try {
            return BigDecimal.valueOf(amountInXu)
                    .movePointRight(3)
                    .setScale(0, RoundingMode.HALF_UP)
                    .longValueExact();
        } catch (ArithmeticException e) {
            return OVERFLOW_SENTINEL;
        }
    }

    private static String resolveOnlineName(MinecraftServer server, UUID uuid) {
        if (server == null || uuid == null || server.getPlayerList() == null) return "-";
        ServerPlayer online = server.getPlayerList().getPlayer(uuid);
        return online != null ? online.getScoreboardName() : "offline";
    }

    public static long xuToHao(double amountInXu) {
        if (!Double.isFinite(amountInXu) || amountInXu <= 0.0) return 0L;
        long exact = tryXuToHao(amountInXu);
        return exact == OVERFLOW_SENTINEL ? Long.MAX_VALUE : exact;
    }

    public static double haoToXu(long amountInHao) {
        return amountInHao / (double) HAO_PER_XU;
    }

    /**
     * Định dạng tiền tệ chi tiết theo ngôn ngữ Client của người chơi (VD: "1 Xu 500 Hào" / "1 Xu 500 Hao").
     */
    public static String formatMoney(ServerPlayer player, long totalHao) {
        return KyoLang.formatMoney(player, totalHao);
    }

    /**
     * Định dạng tiền tệ đa màu sắc (Component) theo ngôn ngữ Client của người chơi.
     */
    public static MutableComponent formatMoneyComponent(ServerPlayer player, long totalHao) {
        return KyoLang.formatMoneyComponent(player, totalHao);
    }

    /**
     * Định dạng tiền tệ rút gọn (15.5k Xu, 1.2M Xu) cho Actionbar / Scoreboard của các mod khác.
     */
    public static MutableComponent formatCompactMoney(ServerPlayer player, long totalHao) {
        return KyoEconomy.formatCompactMoney(player, totalHao);
    }
}