package kyoeconomy.data;

import net.minecraft.world.item.Item;

import java.util.concurrent.ThreadLocalRandom;

public class ShopItem {
    public final String id;
    public final Item item;
    public final String name;
    public final long price;
    public final long minPrice;
    public final long maxPrice;
    public final int slot;
    public final String category;

    private long lockedPrice;
    private double demandScore = 0.0; // [-1.0 (Dư cung) -> +1.0 (Cầu cao)]
    private double marketWave = 0.0;  // [-0.30 -> +0.30] Sóng chứng khoán theo chu kỳ

    private static final double TRADE_SENSITIVITY = 0.0035; // Mỗi 1 vật phẩm giao dịch dịch chuyển 0.35% chỉ số cung cầu
    private static final double MEAN_REVERSION = 0.65;      // Giữ lại 65% áp lực cung cầu qua mỗi phiên 22:00

    public ShopItem(String id, Item item, String name, long price, long minPrice, long maxPrice, int slot, String category) {
        this.id = id;
        this.item = item;
        this.name = name;

        long safeFixed = Math.max(0L, price);
        long safeMin = Math.max(0L, minPrice);
        long safeMax = Math.max(0L, maxPrice);
        if (safeFixed <= 0L && safeMin > 0L && safeMax > 0L && safeMax < safeMin) {
            long tmp = safeMin;
            safeMin = safeMax;
            safeMax = tmp;
        }

        this.price = safeFixed;
        this.minPrice = safeMin;
        this.maxPrice = safeMax;
        this.slot = slot;
        this.category = category;

        rollNewPrice();
    }

    public boolean isDynamic() {
        return this.price <= 0L && this.maxPrice > this.minPrice;
    }

    public long getMidPrice() {
        if (!isDynamic()) {
            return this.price > 0L ? this.price : this.minPrice;
        }
        return this.minPrice + (this.maxPrice - this.minPrice) / 2L;
    }

    public double getTrendPercent() {
        if (!isDynamic()) return 0.0;
        long mid = getMidPrice();
        if (mid <= 0L) return 0.0;
        return ((double) (this.lockedPrice - mid) / mid) * 100.0;
    }

    public double getDemandScore() {
        return this.demandScore;
    }

    public double getMarketWave() {
        return this.marketWave;
    }

    /**
     * Ghi nhận lực MUA từ người chơi -> tăng cầu -> đẩy giá nhích lên.
     */
    public void recordBuy(int amount) {
        if (!isDynamic() || amount <= 0) return;
        double base = Double.isFinite(this.demandScore) ? this.demandScore : 0.0;
        this.demandScore = clamp(base + (amount * TRADE_SENSITIVITY), -1.0, 1.0);
        recalculatePrice();
    }

    /**
     * Ghi nhận lực BÁN từ người chơi -> tăng cung -> kéo giá hạ xuống.
     */
    public void recordSell(int amount) {
        if (!isDynamic() || amount <= 0) return;
        double base = Double.isFinite(this.demandScore) ? this.demandScore : 0.0;
        this.demandScore = clamp(base - (amount * TRADE_SENSITIVITY), -1.0, 1.0);
        recalculatePrice();
    }

    /**
     * Quay nhịp sóng chứng khoán mới & hồi quy dần áp lực cung cầu về mức cân bằng.
     */
    public void rollNewPrice() {
        if (!isDynamic()) {
            this.lockedPrice = this.price > 0L ? this.price : this.minPrice;
            return;
        }
        double nextDemand = Double.isFinite(this.demandScore) ? (this.demandScore * MEAN_REVERSION) : 0.0;
        this.demandScore = clamp(nextDemand, -1.0, 1.0);
        this.marketWave = (ThreadLocalRandom.current().nextDouble() * 0.60) - 0.30; // Dao động sóng [-30%, +30%]
        recalculatePrice();
    }

    private void recalculatePrice() {
        if (!isDynamic()) {
            this.lockedPrice = this.price > 0L ? this.price : this.minPrice;
            return;
        }
        double combinedScore = clamp(this.demandScore + this.marketWave, -1.0, 1.0);
        double halfSpread = (this.maxPrice - this.minPrice) / 2.0;
        double mid = this.minPrice + halfSpread;

        long computed = Math.round(mid + (combinedScore * halfSpread));
        this.lockedPrice = Math.max(this.minPrice, Math.min(this.maxPrice, computed));
    }

    /**
     * Khôi phục trạng thái cung cầu và giá khóa từ market_state.json khi khởi động hoặc reload.
     */
    public void restoreMarketState(double savedDemand, double savedWave, long savedLockedPrice, boolean boundsUnchanged) {
        if (!isDynamic()) {
            this.lockedPrice = this.price > 0L ? this.price : this.minPrice;
            return;
        }
        this.demandScore = clamp(savedDemand, -1.0, 1.0);
        this.marketWave = clamp(savedWave, -0.30, 0.30);
        if (boundsUnchanged && savedLockedPrice > 0L) {
            this.lockedPrice = Math.max(this.minPrice, Math.min(this.maxPrice, savedLockedPrice));
        } else {
            recalculatePrice();
        }
    }

    public long getCurrentPrice() {
        return this.lockedPrice;
    }

    private static double clamp(double val, double min, double max) {
        if (Double.isNaN(val)) {
            return (min <= 0.0 && max >= 0.0) ? 0.0 : (min + (max - min) / 2.0);
        }
        if (val == Double.POSITIVE_INFINITY) return max;
        if (val == Double.NEGATIVE_INFINITY) return min;
        return Math.max(min, Math.min(max, val));
    }
}