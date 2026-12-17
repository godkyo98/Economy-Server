package kyoeconomy.data;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import kyoeconomy.audit.KyoEconomyAuditLog;
import kyoeconomy.config.KyoEconomyConfig;
import kyoeconomy.lang.KyoLang;
import net.minecraft.ChatFormatting;
import net.minecraft.core.UUIDUtil;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public class KyoMarketState extends SavedData {
    public static final int MAX_LISTINGS_PER_PLAYER = 15;

    public enum ClaimResult {
        CLAIMED,
        INVENTORY_FULL,
        EXPIRED_OR_MISSING
    }

    public record ClaimAllResult(int claimedCount, int skippedFullCount, int expiredCount) {
    }

    public record OfflineSaleSummary(UUID sellerUuid, int soldCount, long totalEarnedHao) {
        public static final Codec<OfflineSaleSummary> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                UUIDUtil.CODEC.fieldOf("SellerId").forGetter(OfflineSaleSummary::sellerUuid),
                Codec.INT.fieldOf("SoldCount").forGetter(OfflineSaleSummary::soldCount),
                Codec.LONG.fieldOf("TotalEarnedHao").forGetter(OfflineSaleSummary::totalEarnedHao)
        ).apply(instance, OfflineSaleSummary::new));
    }

    public static final Codec<KyoMarketState> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            MarketItem.CODEC.listOf().optionalFieldOf("Listings", List.of()).forGetter(state -> state.activeListings),
            MarketItem.CODEC.listOf().optionalFieldOf("ExpiredItems", List.of()).forGetter(state -> state.expiredMailbox),
            OfflineSaleSummary.CODEC.listOf().optionalFieldOf("OfflineSales", List.of()).forGetter(state -> state.offlineSales)
    ).apply(instance, KyoMarketState::new));

    public static final SavedDataType<KyoMarketState> TYPE = new SavedDataType<>(
            Identifier.fromNamespaceAndPath("kyoeconomy", "market"),
            KyoMarketState::new,
            CODEC,
            null
    );

    private final List<MarketItem> activeListings = new ArrayList<>();
    private final List<MarketItem> expiredMailbox = new ArrayList<>();
    private final List<OfflineSaleSummary> offlineSales = new ArrayList<>();
    private static int tickCounter = 0;

    public KyoMarketState() {
    }

    private KyoMarketState(List<MarketItem> loadedListings, List<MarketItem> loadedMailbox, List<OfflineSaleSummary> loadedOfflineSales) {
        if (loadedListings != null) {
            this.activeListings.addAll(loadedListings);
        }
        if (loadedMailbox != null) {
            long now = System.currentTimeMillis();
            for (MarketItem mail : loadedMailbox) {
                if (mail.getMailExpiresAt() <= 0L) {
                    mail.startMailRetention(now);
                }
                this.expiredMailbox.add(mail);
            }
        }
        if (loadedOfflineSales != null) {
            this.offlineSales.addAll(loadedOfflineSales);
        }
    }

    public static KyoMarketState getServerState(MinecraftServer server) {
        return server.getLevel(Level.OVERWORLD).getDataStorage().computeIfAbsent(TYPE);
    }

    private static String describeItem(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return "minecraft:air x0";
        return BuiltInRegistries.ITEM.getKey(stack.getItem()) + " x" + stack.getCount();
    }

    public static boolean canFitEntireStack(ServerPlayer player, ItemStack stackToAdd) {
        if (stackToAdd == null || stackToAdd.isEmpty()) {
            return true;
        }
        int remaining = stackToAdd.getCount();
        int maxStack = Math.max(1, stackToAdd.getMaxStackSize());
        var inv = player.getInventory();
        int mainSize = Math.min(36, inv.getContainerSize());

        for (int i = 0; i < mainSize && remaining > 0; i++) {
            ItemStack slotStack = inv.getItem(i);
            if (slotStack.isEmpty()) {
                remaining -= maxStack;
            } else if (ItemStack.isSameItemSameComponents(slotStack, stackToAdd)) {
                int slotLimit = Math.min(maxStack, slotStack.getMaxStackSize());
                int room = Math.max(0, slotLimit - slotStack.getCount());
                remaining -= room;
            }
        }
        return remaining <= 0;
    }

    public static void tick(MinecraftServer server) {
        if (++tickCounter < 1200) return; // 60 giây (1200 ticks)
        tickCounter = 0;

        if (server == null || server.getLevel(Level.OVERWORLD) == null) return;
        KyoMarketState state = getServerState(server);
        state.processExpiredListings(server);
    }

    public void processExpiredListings(MinecraftServer server) {
        boolean changed = false;
        long now = System.currentTimeMillis();
        String ahCmd = KyoEconomyConfig.CMD_AH.getFirst();

        // 1. Chuyển các món treo trên chợ quá 7 ngày vào Hòm Thư Hoàn Trả
        if (!this.activeListings.isEmpty()) {
            Iterator<MarketItem> activeIt = this.activeListings.iterator();
            while (activeIt.hasNext()) {
                MarketItem item = activeIt.next();
                if (item.isExpired()) {
                    activeIt.remove();
                    item.startMailRetention(now);
                    this.expiredMailbox.add(item);
                    changed = true;

                    KyoEconomyAuditLog.logMarket(
                            "AH_LISTING_TO_MAIL",
                            "id=" + item.getId()
                                    + " seller=" + item.getSellerUuid() + "(" + item.getSellerName() + ")"
                                    + " item=" + describeItem(item.getItemStack())
                                    + " priceHao=" + item.getPrice()
                    );

                    if (server != null) {
                        ServerPlayer onlineSeller = server.getPlayerList().getPlayer(item.getSellerUuid());
                        if (onlineSeller != null) {
                            onlineSeller.sendSystemMessage(Component.empty()
                                    .append(Component.literal(KyoLang.tr(onlineSeller, "gui.ah.broadcast.prefix")).withStyle(ChatFormatting.DARK_PURPLE, ChatFormatting.BOLD))
                                    .append(KyoLang.formatComponents(
                                            onlineSeller, "gui.ah.msg.expired_to_mail",
                                            Map.of("{item}", item.getItemStack().getHoverName()),
                                            "{cmd}", ahCmd
                                    ).withStyle(ChatFormatting.YELLOW)));
                        }
                    }
                }
            }
        }

        // 2. Xóa vĩnh viễn các món nằm trong Hòm Thư quá 7 ngày không nhận
        if (!this.expiredMailbox.isEmpty()) {
            Iterator<MarketItem> mailIt = this.expiredMailbox.iterator();
            while (mailIt.hasNext()) {
                MarketItem mail = mailIt.next();
                if (mail.getMailExpiresAt() <= 0L) {
                    mail.startMailRetention(now);
                    changed = true;
                } else if (mail.isMailExpired()) {
                    mailIt.remove();
                    changed = true;

                    KyoEconomyAuditLog.logMarket(
                            "AH_MAIL_EXPIRED_DELETED",
                            "id=" + mail.getId()
                                    + " owner=" + mail.getSellerUuid() + "(" + mail.getSellerName() + ")"
                                    + " item=" + describeItem(mail.getItemStack())
                                    + " priceHao=" + mail.getPrice()
                    );

                    if (server != null) {
                        ServerPlayer onlineSeller = server.getPlayerList().getPlayer(mail.getSellerUuid());
                        if (onlineSeller != null) {
                            onlineSeller.sendSystemMessage(Component.empty()
                                    .append(Component.literal(KyoLang.tr(onlineSeller, "gui.ah.broadcast.prefix")).withStyle(ChatFormatting.DARK_RED, ChatFormatting.BOLD))
                                    .append(KyoLang.formatComponents(
                                            onlineSeller, "gui.ah.mail.permanently_lost",
                                            Map.of("{item}", mail.getItemStack().getHoverName())
                                    ).withStyle(ChatFormatting.RED)));
                        }
                    }
                }
            }
        }

        if (changed) {
            this.setDirty();
        }
    }

    public void recordOfflineSale(UUID sellerUuid, long netEarnedHao) {
        if (sellerUuid == null || netEarnedHao <= 0L) return;

        for (int i = 0; i < this.offlineSales.size(); i++) {
            OfflineSaleSummary existing = this.offlineSales.get(i);
            if (existing.sellerUuid().equals(sellerUuid)) {
                long mergedEarned;
                try {
                    mergedEarned = Math.addExact(existing.totalEarnedHao(), netEarnedHao);
                } catch (ArithmeticException e) {
                    mergedEarned = Long.MAX_VALUE;
                }
                int mergedCount = existing.soldCount() < Integer.MAX_VALUE ? existing.soldCount() + 1 : Integer.MAX_VALUE;
                this.offlineSales.set(i, new OfflineSaleSummary(sellerUuid, mergedCount, mergedEarned));
                this.setDirty();
                return;
            }
        }

        this.offlineSales.add(new OfflineSaleSummary(sellerUuid, 1, netEarnedHao));
        this.setDirty();
    }

    public OfflineSaleSummary consumeOfflineSales(UUID sellerUuid) {
        if (sellerUuid == null) return null;

        Iterator<OfflineSaleSummary> it = this.offlineSales.iterator();
        while (it.hasNext()) {
            OfflineSaleSummary summary = it.next();
            if (summary.sellerUuid().equals(sellerUuid)) {
                it.remove();
                this.setDirty();
                return summary;
            }
        }
        return null;
    }

    public List<MarketItem> getListings() {
        return Collections.unmodifiableList(this.activeListings);
    }

    public MarketItem findListingById(UUID listingId) {
        if (listingId == null) return null;
        for (MarketItem item : this.activeListings) {
            if (item.getId().equals(listingId)) {
                return item;
            }
        }
        return null;
    }

    public int countActiveListings(UUID sellerUuid) {
        int count = 0;
        for (MarketItem item : this.activeListings) {
            if (!item.isExpired() && item.getSellerUuid().equals(sellerUuid)) {
                count++;
            }
        }
        return count;
    }

    public int countOtherListings(UUID viewerUuid) {
        int count = 0;
        for (MarketItem item : this.activeListings) {
            if (!item.isExpired() && !item.getSellerUuid().equals(viewerUuid)) {
                count++;
            }
        }
        return count;
    }

    public void addListing(MarketItem item) {
        this.activeListings.add(item);
        this.setDirty();
    }

    public void addReturnMail(UUID ownerUuid, String ownerName, ItemStack stack) {
        if (ownerUuid == null || stack == null || stack.isEmpty()) return;
        MarketItem mail = new MarketItem(
                UUID.randomUUID(),
                ownerUuid,
                ownerName != null ? ownerName : "",
                stack.copy(),
                0L
        );
        mail.startMailRetention(System.currentTimeMillis());
        this.expiredMailbox.add(mail);
        this.setDirty();

        KyoEconomyAuditLog.logMarket(
                "AH_MAIL_RETURN_ADDED",
                "id=" + mail.getId()
                        + " owner=" + ownerUuid + "(" + mail.getSellerName() + ")"
                        + " item=" + describeItem(mail.getItemStack())
        );
    }

    public boolean updateListingPrice(UUID listingId, UUID ownerUuid, long newPrice) {
        for (MarketItem item : this.activeListings) {
            if (item.getId().equals(listingId) && item.getSellerUuid().equals(ownerUuid) && !item.isExpired()) {
                item.setPrice(newPrice);
                this.setDirty();
                return true;
            }
        }
        return false;
    }

    public boolean removeListing(UUID id) {
        boolean removed = this.activeListings.removeIf(item -> item.getId().equals(id));
        if (removed) {
            this.setDirty();
        }
        return removed;
    }

    public List<MarketItem> getPlayerMail(UUID playerUuid) {
        List<MarketItem> result = new ArrayList<>();
        for (MarketItem item : this.expiredMailbox) {
            if (item.getSellerUuid().equals(playerUuid) && !item.isMailExpired()) {
                result.add(item);
            }
        }
        return result;
    }

    public int countPlayerMail(UUID playerUuid) {
        int count = 0;
        for (MarketItem item : this.expiredMailbox) {
            if (item.getSellerUuid().equals(playerUuid) && !item.isMailExpired()) {
                count++;
            }
        }
        return count;
    }

    public long getEarliestMailRemainingMillis(UUID playerUuid) {
        long earliest = Long.MAX_VALUE;
        for (MarketItem item : this.expiredMailbox) {
            if (item.getSellerUuid().equals(playerUuid) && !item.isMailExpired()) {
                long rem = item.getMailRemainingMillis();
                if (rem < earliest) {
                    earliest = rem;
                }
            }
        }
        return earliest == Long.MAX_VALUE ? 0L : earliest;
    }

    public ClaimResult claimMailItemWithResult(ServerPlayer player, UUID mailItemId) {
        MarketItem target = null;
        for (MarketItem item : this.expiredMailbox) {
            if (item.getId().equals(mailItemId) && item.getSellerUuid().equals(player.getUUID())) {
                target = item;
                break;
            }
        }
        if (target == null) {
            return ClaimResult.EXPIRED_OR_MISSING;
        }
        final UUID targetId = target.getId();
        final ItemStack targetSnapshot = target.getItemStack().copy();
        final long targetPrice = target.getPrice();
        if (target.isMailExpired()) {
            this.expiredMailbox.removeIf(m -> m.getId().equals(targetId));
            this.setDirty();
            KyoEconomyAuditLog.logMarket(
                    "AH_MAIL_EXPIRED_DELETED",
                    "id=" + targetId
                            + " owner=" + player.getUUID() + "(" + player.getScoreboardName() + ")"
                            + " item=" + describeItem(targetSnapshot)
                            + " priceHao=" + targetPrice
            );
            return ClaimResult.EXPIRED_OR_MISSING;
        }

        if (!canFitEntireStack(player, targetSnapshot)) {
            return ClaimResult.INVENTORY_FULL;
        }

        if (!player.getInventory().add(targetSnapshot.copy())) {
            return ClaimResult.INVENTORY_FULL;
        }

        this.expiredMailbox.removeIf(m -> m.getId().equals(targetId));
        this.setDirty();
        KyoEconomyAuditLog.logMarket(
                "AH_MAIL_CLAIMED",
                "id=" + targetId
                        + " owner=" + player.getUUID() + "(" + player.getScoreboardName() + ")"
                        + " item=" + describeItem(targetSnapshot)
                        + " priceHao=" + targetPrice
        );
        return ClaimResult.CLAIMED;
    }

    public ClaimAllResult claimAllMailWithResult(ServerPlayer player) {
        List<MarketItem> playerMail = getPlayerMail(player.getUUID());
        if (playerMail.isEmpty()) {
            return new ClaimAllResult(0, 0, 0);
        }

        int claimed = 0;
        int skippedFull = 0;
        int expired = 0;
        boolean dirty = false;

        for (MarketItem mail : playerMail) {
            final UUID mailId = mail.getId();
            final ItemStack mailSnapshot = mail.getItemStack().copy();
            final long mailPrice = mail.getPrice();
            if (mail.isMailExpired()) {
                if (this.expiredMailbox.removeIf(m -> m.getId().equals(mailId))) {
                    expired++;
                    dirty = true;
                    KyoEconomyAuditLog.logMarket(
                            "AH_MAIL_EXPIRED_DELETED",
                            "id=" + mailId
                                    + " owner=" + player.getUUID() + "(" + player.getScoreboardName() + ")"
                                    + " item=" + describeItem(mailSnapshot)
                                    + " priceHao=" + mailPrice
                    );
                }
                continue;
            }

            if (!canFitEntireStack(player, mailSnapshot)) {
                skippedFull++;
                continue;
            }

            if (player.getInventory().add(mailSnapshot.copy())) {
                this.expiredMailbox.removeIf(m -> m.getId().equals(mailId));
                claimed++;
                dirty = true;
            } else {
                skippedFull++;
            }
        }

        if (dirty) {
            this.setDirty();
        }
        if (claimed > 0 || expired > 0) {
            KyoEconomyAuditLog.logMarket(
                    "AH_MAIL_CLAIM_ALL",
                    "owner=" + player.getUUID() + "(" + player.getScoreboardName() + ")"
                            + " claimed=" + claimed + " skippedFull=" + skippedFull + " expired=" + expired
            );
        }
        return new ClaimAllResult(claimed, skippedFull, expired);
    }

    public boolean claimMailItem(ServerPlayer player, UUID mailItemId) {
        return claimMailItemWithResult(player, mailItemId) == ClaimResult.CLAIMED;
    }

    public int claimAllMail(ServerPlayer player) {
        return claimAllMailWithResult(player).claimedCount();
    }
}