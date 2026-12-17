package kyoeconomy.data;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.UUIDUtil;
import net.minecraft.world.item.ItemStack;

import java.util.Objects;
import java.util.UUID;

public class MarketItem {
    public static final long EXPIRY_DURATION_MS = 7L * 24L * 60L * 60L * 1000L; // 7 ngày treo bán trên chợ
    public static final long MAIL_RETENTION_MS = 7L * 24L * 60L * 60L * 1000L;  // 7 ngày lưu trong Hòm Thư trước khi mất trắng

    public static final Codec<MarketItem> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            UUIDUtil.CODEC.fieldOf("Id").forGetter(MarketItem::getId),
            UUIDUtil.CODEC.fieldOf("SellerId").forGetter(MarketItem::getSellerUuid),
            Codec.STRING.fieldOf("SellerName").forGetter(MarketItem::getSellerName),
            ItemStack.CODEC.fieldOf("Item").forGetter(MarketItem::getItemStack),
            Codec.LONG.fieldOf("Price").forGetter(MarketItem::getPrice),
            Codec.LONG.optionalFieldOf("CreatedAt", 0L).forGetter(MarketItem::getCreatedAt),
            Codec.LONG.optionalFieldOf("MailExpiresAt", 0L).forGetter(MarketItem::getMailExpiresAt)
    ).apply(instance, MarketItem::new));

    private final UUID id;
    private final UUID sellerUuid;
    private final String sellerName;
    private final ItemStack itemStack;
    private long price;
    private final long createdAt;
    private long mailExpiresAt;

    public MarketItem(UUID id, UUID sellerUuid, String sellerName, ItemStack itemStack, long price) {
        this(id, sellerUuid, sellerName, itemStack, price, System.currentTimeMillis(), 0L);
    }

    public MarketItem(UUID id, UUID sellerUuid, String sellerName, ItemStack itemStack, long price, long createdAt) {
        this(id, sellerUuid, sellerName, itemStack, price, createdAt, 0L);
    }

    public MarketItem(UUID id, UUID sellerUuid, String sellerName, ItemStack itemStack, long price, long createdAt, long mailExpiresAt) {
        this.id = id;
        this.sellerUuid = sellerUuid;
        this.sellerName = sellerName != null ? sellerName : "";
        this.itemStack = itemStack != null ? itemStack : ItemStack.EMPTY;
        this.price = Math.max(10L, price);
        this.createdAt = createdAt > 0L ? createdAt : System.currentTimeMillis();
        this.mailExpiresAt = Math.max(0L, mailExpiresAt);
    }

    public UUID getId() {
        return this.id;
    }

    public UUID getSellerUuid() {
        return this.sellerUuid;
    }

    public String getSellerName() {
        return this.sellerName;
    }

    public ItemStack getItemStack() {
        return this.itemStack;
    }

    public long getPrice() {
        return this.price;
    }

    public void setPrice(long newPrice) {
        this.price = Math.max(10L, newPrice);
    }

    public long getCreatedAt() {
        return this.createdAt;
    }

    public long getMailExpiresAt() {
        return this.mailExpiresAt;
    }

    public void startMailRetention(long nowMs) {
        long base = nowMs > 0L ? nowMs : System.currentTimeMillis();
        this.mailExpiresAt = (Long.MAX_VALUE - base < MAIL_RETENTION_MS)
                ? Long.MAX_VALUE
                : (base + MAIL_RETENTION_MS);
    }

    public long getRemainingMillis() {
        long elapsed = Math.max(0L, System.currentTimeMillis() - this.createdAt);
        return Math.max(0L, EXPIRY_DURATION_MS - elapsed);
    }

    public boolean isExpired() {
        return (System.currentTimeMillis() - this.createdAt) >= EXPIRY_DURATION_MS;
    }

    public long getMailRemainingMillis() {
        if (this.mailExpiresAt <= 0L) {
            return MAIL_RETENTION_MS;
        }
        long remaining = this.mailExpiresAt - System.currentTimeMillis();
        return Math.max(0L, Math.min(MAIL_RETENTION_MS, remaining));
    }

    public boolean isMailExpired() {
        return this.mailExpiresAt > 0L && System.currentTimeMillis() >= this.mailExpiresAt;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof MarketItem other)) return false;
        return Objects.equals(this.id, other.id);
    }

    @Override
    public int hashCode() {
        return Objects.hashCode(this.id);
    }
}