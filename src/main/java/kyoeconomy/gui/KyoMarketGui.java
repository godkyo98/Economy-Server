package kyoeconomy.gui;

import eu.pb4.sgui.api.ClickType;
import eu.pb4.sgui.api.elements.GuiElementBuilder;
import eu.pb4.sgui.api.gui.SimpleGui;
import kyoeconomy.audit.KyoEconomyAuditLog;
import kyoeconomy.config.KyoEconomyConfig;
import kyoeconomy.data.KyoEconomyState;
import kyoeconomy.data.KyoMarketState;
import kyoeconomy.data.MarketItem;
import kyoeconomy.lang.KyoLang;
import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public class KyoMarketGui extends SimpleGui {

    public enum ViewMode {
        HUB,
        BUY,
        SELL,
        MAILBOX
    }

    private enum StallClickMode {
        EDIT_PRICE("gui.ah.sell.mode_price", ChatFormatting.GREEN, Items.EMERALD),
        RECLAIM("gui.ah.sell.mode_reclaim", ChatFormatting.YELLOW, Items.HOPPER);

        final String langKey;
        final ChatFormatting color;
        final Item icon;

        StallClickMode(String langKey, ChatFormatting color, Item icon) {
            this.langKey = langKey;
            this.color = color;
            this.icon = icon;
        }

        StallClickMode next() {
            StallClickMode[] values = values();
            return values[(this.ordinal() + 1) % values.length];
        }
    }

    private enum MarketCategoryFilter {
        ALL("gui.ah.filter.all"),
        EQUIPMENT("gui.ah.filter.equipment"),
        BLOCKS("gui.ah.filter.blocks"),
        FOOD("gui.ah.filter.food"),
        MATERIALS("gui.ah.filter.materials"),
        SPECIAL("gui.ah.filter.special");

        final String langKey;

        MarketCategoryFilter(String langKey) {
            this.langKey = langKey;
        }

        MarketCategoryFilter next() {
            MarketCategoryFilter[] values = values();
            return values[(this.ordinal() + 1) % values.length];
        }
    }

    private enum MarketSortMode {
        NEWEST("gui.ah.sort.newest"),
        PRICE_ASC("gui.ah.sort.price_asc"),
        PRICE_DESC("gui.ah.sort.price_desc"),
        EXPIRING_SOON("gui.ah.sort.expiring");

        final String langKey;

        MarketSortMode(String langKey) {
            this.langKey = langKey;
        }

        MarketSortMode next() {
            MarketSortMode[] values = values();
            return values[(this.ordinal() + 1) % values.length];
        }
    }

    private static final long[] PRICE_STEPS_HAO = {
            10L,          // 0.01 Xu
            100L,         // 0.1 Xu
            1_000L,       // 1 Xu
            10_000L,      // 10 Xu
            100_000L,     // 100 Xu
            1_000_000L,   // 1,000 Xu
            10_000_000L   // 10,000 Xu
    };

    private static final long MAX_PRICE_HAO = 1_000_000_000_000_000L; // 1,000 tỷ Xu
    private static final int ITEMS_PER_PAGE = 45;

    private final ViewMode viewMode;
    private int currentPage = 0;

    private MarketCategoryFilter filter = MarketCategoryFilter.ALL;
    private MarketSortMode sortMode = MarketSortMode.NEWEST;

    private StallClickMode stallMode = StallClickMode.EDIT_PRICE;
    private int stepIndex = 2; // Mặc định: 1 Xu (1,000 Hào)
    private ItemStack draftItem = ItemStack.EMPTY;
    private int draftInventorySlot = -1;
    private long draftPriceHao = 0L;

    public KyoMarketGui(ServerPlayer player) {
        super(MenuType.GENERIC_9x3, player, false);
        this.viewMode = ViewMode.HUB;
        KyoMarketState.getServerState(player.level().getServer()).processExpiredListings(player.level().getServer());
        renderHub();
    }

    public KyoMarketGui(ServerPlayer player, ViewMode mode) {
        super(MenuType.GENERIC_9x6, player, false);
        this.viewMode = (mode == null || mode == ViewMode.HUB) ? ViewMode.BUY : mode;
        KyoMarketState.getServerState(player.level().getServer()).processExpiredListings(player.level().getServer());
        renderPage();
    }

    private static String describeItem(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return "minecraft:air x0";
        return BuiltInRegistries.ITEM.getKey(stack.getItem()) + " x" + stack.getCount();
    }

    private static long computeMarketTaxHao(long priceHao) {
        if (priceHao <= 0L) return 0L;
        return (priceHao / 100L) * 5L + ((priceHao % 100L) * 5L) / 100L;
    }

    private void switchView(ViewMode targetMode) {
        clearDraft(false);
        this.close();
        if (targetMode == ViewMode.HUB) {
            new KyoMarketGui(this.player).open();
            this.player.level().playSound(null, this.player.blockPosition(), SoundEvents.CHEST_CLOSE, SoundSource.PLAYERS, 0.5f, 0.9f);
        } else {
            new KyoMarketGui(this.player, targetMode).open();
            this.player.level().playSound(null, this.player.blockPosition(), SoundEvents.CHEST_OPEN, SoundSource.PLAYERS, 0.5f, 1.0f);
        }
    }

    private long getCurrentStepHao() {
        return PRICE_STEPS_HAO[stepIndex];
    }

    private static long safeAdjustPrice(long current, long magnitude, boolean increase) {
        long minPrice = 10L;
        if (increase) {
            return (current > MAX_PRICE_HAO - magnitude) ? MAX_PRICE_HAO : Math.max(minPrice, current + magnitude);
        }
        return (current - minPrice <= magnitude) ? minPrice : current - magnitude;
    }

    private MutableComponent formatMoney(long totalHao) {
        return KyoLang.formatMoneyComponent(this.player, totalHao);
    }

    private String formatRemainingTime(long remainingMs) {
        long totalMinutes = Math.max(1L, remainingMs / 60_000L);
        long totalHours = totalMinutes / 60L;
        if (totalHours >= 24L) {
            long days = totalHours / 24L;
            long hours = totalHours % 24L;
            return KyoLang.tr(
                    this.player, "gui.ah.time_left_days",
                    "{days}", String.valueOf(days),
                    "{hours}", String.valueOf(hours)
            );
        }
        long minutes = totalMinutes % 60L;
        return KyoLang.tr(
                this.player, "gui.ah.time_left",
                "{hours}", String.valueOf(totalHours),
                "{minutes}", String.valueOf(minutes)
        );
    }

    private void renderHub() {
        KyoMarketState marketState = KyoMarketState.getServerState(this.player.level().getServer());
        int otherListings = marketState.countOtherListings(this.player.getUUID());
        int myListings = marketState.countActiveListings(this.player.getUUID());
        int myMail = marketState.countPlayerMail(this.player.getUUID());

        this.setTitle(Component.literal(KyoLang.tr(this.player, "gui.ah.hub.title"))
                .withStyle(ChatFormatting.DARK_PURPLE, ChatFormatting.BOLD));

        for (int i = 0; i < this.getSize(); i++) {
            this.setSlot(i, GuiElementBuilder.from(new ItemStack(Items.GLASS_PANE)).setName(Component.empty()));
        }

        this.setSlot(11, GuiElementBuilder.from(new ItemStack(Items.EMERALD))
                .setName(Component.literal(KyoLang.tr(this.player, "gui.ah.hub.buy.name"))
                        .withStyle(ChatFormatting.GREEN, ChatFormatting.BOLD))
                .addLoreLine(Component.literal(KyoLang.tr(this.player, "gui.ah.hub.buy.lore1")).withStyle(ChatFormatting.GRAY))
                .addLoreLine(Component.literal(KyoLang.tr(this.player, "gui.ah.hub.buy.lore2", "{count}", String.valueOf(otherListings)))
                        .withStyle(ChatFormatting.AQUA))
                .setCallback((idx, t, act, gui) -> switchView(ViewMode.BUY)));

        this.setSlot(13, GuiElementBuilder.from(new ItemStack(Items.GOLD_INGOT))
                .setName(Component.literal(KyoLang.tr(this.player, "gui.ah.hub.sell.name"))
                        .withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD))
                .addLoreLine(Component.literal(KyoLang.tr(this.player, "gui.ah.hub.sell.lore1")).withStyle(ChatFormatting.GRAY))
                .addLoreLine(Component.literal(KyoLang.tr(
                        this.player, "gui.ah.hub.sell.lore2",
                        "{used}", String.valueOf(myListings),
                        "{max}", String.valueOf(KyoMarketState.MAX_LISTINGS_PER_PLAYER)
                )).withStyle(ChatFormatting.YELLOW))
                .setCallback((idx, t, act, gui) -> switchView(ViewMode.SELL)));

        this.setSlot(15, GuiElementBuilder.from(new ItemStack(myMail > 0 ? Items.ENDER_CHEST : Items.CHEST))
                .glow(myMail > 0)
                .setName(Component.literal(KyoLang.tr(this.player, "gui.ah.hub.mail.name", "{count}", String.valueOf(myMail)))
                        .withStyle(myMail > 0 ? ChatFormatting.LIGHT_PURPLE : ChatFormatting.GRAY, ChatFormatting.BOLD))
                .addLoreLine(Component.literal(KyoLang.tr(this.player, "gui.ah.hub.mail.lore1")).withStyle(ChatFormatting.GRAY))
                .addLoreLine(Component.literal(KyoLang.tr(this.player, "gui.ah.btn.mailbox_warn")).withStyle(ChatFormatting.RED))
                .setCallback((idx, t, act, gui) -> switchView(ViewMode.MAILBOX)));
    }

    private void renderPage() {
        if (viewMode == ViewMode.HUB) {
            renderHub();
            return;
        }

        for (int i = 0; i < this.getSize(); i++) {
            this.clearSlot(i);
        }

        switch (viewMode) {
            case BUY -> renderBuyPage();
            case SELL -> renderSellPage();
            case MAILBOX -> renderMailboxPage();
            default -> renderHub();
        }
    }

    private void renderBuyPage() {
        KyoMarketState marketState = KyoMarketState.getServerState(this.player.level().getServer());
        this.setTitle(Component.literal(KyoLang.tr(this.player, "gui.ah.buy.title"))
                .withStyle(ChatFormatting.GREEN, ChatFormatting.BOLD));

        List<MarketItem> filtered = new ArrayList<>();
        for (MarketItem item : marketState.getListings()) {
            if (!item.isExpired()
                    && !item.getSellerUuid().equals(this.player.getUUID())
                    && matchesFilter(item)) {
                filtered.add(item);
            }
        }

        switch (sortMode) {
            case NEWEST -> filtered.sort(Comparator.comparingLong(MarketItem::getCreatedAt).reversed());
            case PRICE_ASC -> filtered.sort(Comparator.comparingLong(MarketItem::getPrice));
            case PRICE_DESC -> filtered.sort(Comparator.comparingLong(MarketItem::getPrice).reversed());
            case EXPIRING_SOON -> filtered.sort(Comparator.comparingLong(MarketItem::getRemainingMillis));
        }

        int maxPages = Math.max(1, (int) Math.ceil((double) filtered.size() / ITEMS_PER_PAGE));
        if (currentPage >= maxPages) currentPage = maxPages - 1;
        if (currentPage < 0) currentPage = 0;

        int startIndex = currentPage * ITEMS_PER_PAGE;
        int endIndex = Math.min(startIndex + ITEMS_PER_PAGE, filtered.size());

        for (int i = startIndex; i < endIndex; i++) {
            MarketItem listing = filtered.get(i);
            final UUID listingId = listing.getId();
            final long expectedPriceHao = listing.getPrice();
            long remainingMs = listing.getRemainingMillis();
            ChatFormatting timeColor = remainingMs < (6L * 60L * 60L * 1000L) ? ChatFormatting.RED : ChatFormatting.YELLOW;

            GuiElementBuilder elementBuilder = GuiElementBuilder.from(listing.getItemStack().copy())
                    .addLoreLine(Component.literal(""))
                    .addLoreLine(KyoLang.formatComponents(
                            this.player, "gui.ah.lore.seller",
                            Map.of("{player}", Component.literal(listing.getSellerName()).withStyle(ChatFormatting.WHITE))
                    ).withStyle(ChatFormatting.GRAY))
                    .addLoreLine(KyoLang.formatComponents(
                            this.player, "gui.ah.lore.price",
                            Map.of("{money}", formatMoney(expectedPriceHao))
                    ).withStyle(ChatFormatting.GRAY))
                    .addLoreLine(KyoLang.formatComponents(
                            this.player, "gui.ah.lore.expires",
                            Map.of("{time}", Component.literal(formatRemainingTime(remainingMs)).withStyle(timeColor))
                    ).withStyle(ChatFormatting.GRAY))
                    .addLoreLine(Component.literal(""))
                    .addLoreLine(Component.literal(KyoLang.tr(this.player, "gui.ah.lore.click_buy")).withStyle(ChatFormatting.GREEN))
                    .setCallback((index, type, action, gui) -> buyItem(listingId, expectedPriceHao));

            this.setSlot(i - startIndex, elementBuilder);
        }

        for (int slot = 45; slot < 54; slot++) {
            this.setSlot(slot, GuiElementBuilder.from(new ItemStack(Items.GLASS_PANE)).setName(Component.empty()));
        }

        this.setSlot(45, GuiElementBuilder.from(new ItemStack(Items.OAK_DOOR))
                .setName(Component.literal(KyoLang.tr(this.player, "gui.ah.btn.back_hub")).withStyle(ChatFormatting.YELLOW, ChatFormatting.BOLD))
                .setCallback((index, type, action, gui) -> switchView(ViewMode.HUB)));

        if (currentPage > 0) {
            this.setSlot(46, GuiElementBuilder.from(new ItemStack(Items.ARROW))
                    .setName(Component.literal(KyoLang.tr(this.player, "gui.common.prev_page")).withStyle(ChatFormatting.YELLOW))
                    .setCallback((index, type, action, gui) -> {
                        currentPage--;
                        this.player.level().playSound(null, this.player.blockPosition(), SoundEvents.UI_BUTTON_CLICK.value(), SoundSource.PLAYERS, 0.5f, 1.0f);
                        renderPage();
                    }));
        }

        String filterName = KyoLang.tr(this.player, filter.langKey);
        this.setSlot(47, GuiElementBuilder.from(new ItemStack(Items.HOPPER))
                .setName(Component.literal(KyoLang.tr(this.player, "gui.ah.btn.filter", "{filter}", filterName))
                        .withStyle(ChatFormatting.AQUA, ChatFormatting.BOLD))
                .addLoreLine(Component.literal(KyoLang.tr(this.player, "gui.ah.btn.filter_lore")).withStyle(ChatFormatting.GRAY))
                .setCallback((index, type, action, gui) -> {
                    filter = type.isRight ? MarketCategoryFilter.ALL : filter.next();
                    currentPage = 0;
                    this.player.level().playSound(null, this.player.blockPosition(), SoundEvents.UI_BUTTON_CLICK.value(), SoundSource.PLAYERS, 0.5f, 1.0f);
                    renderPage();
                }));

        this.setSlot(49, GuiElementBuilder.from(new ItemStack(Items.PAPER))
                .setName(Component.literal(KyoLang.tr(
                        this.player, "gui.common.page_info",
                        "{page}", String.valueOf(currentPage + 1),
                        "{total}", String.valueOf(maxPages)
                )).withStyle(ChatFormatting.WHITE)));

        String sortName = KyoLang.tr(this.player, sortMode.langKey);
        this.setSlot(51, GuiElementBuilder.from(new ItemStack(Items.COMPARATOR))
                .setName(Component.literal(KyoLang.tr(this.player, "gui.ah.btn.sort", "{sort}", sortName))
                        .withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD))
                .addLoreLine(Component.literal(KyoLang.tr(this.player, "gui.ah.btn.sort_lore")).withStyle(ChatFormatting.GRAY))
                .setCallback((index, type, action, gui) -> {
                    sortMode = sortMode.next();
                    currentPage = 0;
                    this.player.level().playSound(null, this.player.blockPosition(), SoundEvents.UI_BUTTON_CLICK.value(), SoundSource.PLAYERS, 0.5f, 1.1f);
                    renderPage();
                }));

        if (currentPage < maxPages - 1) {
            this.setSlot(53, GuiElementBuilder.from(new ItemStack(Items.ARROW))
                    .setName(Component.literal(KyoLang.tr(this.player, "gui.common.next_page")).withStyle(ChatFormatting.YELLOW))
                    .setCallback((index, type, action, gui) -> {
                        currentPage++;
                        this.player.level().playSound(null, this.player.blockPosition(), SoundEvents.UI_BUTTON_CLICK.value(), SoundSource.PLAYERS, 0.5f, 1.0f);
                        renderPage();
                    }));
        }
    }

    private void renderSellPage() {
        KyoMarketState marketState = KyoMarketState.getServerState(this.player.level().getServer());
        List<MarketItem> myListings = new ArrayList<>();
        for (MarketItem item : marketState.getListings()) {
            if (!item.isExpired() && item.getSellerUuid().equals(this.player.getUUID())) {
                myListings.add(item);
            }
        }
        myListings.sort(Comparator.comparingLong(MarketItem::getCreatedAt).reversed());

        int usedSlots = myListings.size();
        int myMailCount = marketState.countPlayerMail(this.player.getUUID());
        String stepStr = KyoLang.formatMoney(this.player, getCurrentStepHao());
        String modeText = KyoLang.tr(this.player, stallMode.langKey);

        this.setTitle(Component.literal(KyoLang.tr(
                this.player, "gui.ah.sell.title",
                "{used}", String.valueOf(usedSlots),
                "{max}", String.valueOf(KyoMarketState.MAX_LISTINGS_PER_PLAYER)
        )).withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD));

        for (int i = 0; i < Math.min(myListings.size(), ITEMS_PER_PAGE); i++) {
            MarketItem listing = myListings.get(i);
            final UUID listingId = listing.getId();
            long priceInHao = listing.getPrice();
            long remainingMs = listing.getRemainingMillis();
            ChatFormatting timeColor = remainingMs < (6L * 60L * 60L * 1000L) ? ChatFormatting.RED : ChatFormatting.YELLOW;

            GuiElementBuilder builder = GuiElementBuilder.from(listing.getItemStack().copy())
                    .addLoreLine(Component.empty())
                    .addLoreLine(KyoLang.formatComponents(
                            this.player, "gui.ah.lore.price",
                            Map.of("{money}", formatMoney(priceInHao))
                    ).withStyle(ChatFormatting.GRAY))
                    .addLoreLine(KyoLang.formatComponents(
                            this.player, "gui.ah.lore.expires",
                            Map.of("{time}", Component.literal(formatRemainingTime(remainingMs)).withStyle(timeColor))
                    ).withStyle(ChatFormatting.GRAY))
                    .addLoreLine(Component.empty());

            if (stallMode == StallClickMode.EDIT_PRICE) {
                builder.addLoreLine(Component.literal(KyoLang.tr(this.player, "gui.ah.sell.hint_price", "{step}", stepStr))
                        .withStyle(ChatFormatting.YELLOW));
                builder.addLoreLine(Component.literal(KyoLang.tr(this.player, "gui.ah.sell.hint_quick_reclaim"))
                        .withStyle(ChatFormatting.DARK_GRAY));
            } else {
                builder.addLoreLine(Component.literal(KyoLang.tr(this.player, "gui.ah.lore.own_item"))
                        .withStyle(ChatFormatting.YELLOW, ChatFormatting.BOLD));
            }

            builder.setCallback((index, type, action, gui) -> handleMyListingClick(listingId, type, action));
            this.setSlot(i, builder);
        }

        for (int slot = 45; slot < 54; slot++) {
            this.setSlot(slot, GuiElementBuilder.from(new ItemStack(Items.GLASS_PANE)).setName(Component.empty()));
        }

        this.setSlot(45, GuiElementBuilder.from(new ItemStack(Items.OAK_DOOR))
                .setName(Component.literal(KyoLang.tr(this.player, "gui.ah.btn.back_hub")).withStyle(ChatFormatting.YELLOW, ChatFormatting.BOLD))
                .setCallback((index, type, action, gui) -> switchView(ViewMode.HUB)));

        Item stepIcon = switch (stepIndex) {
            case 0 -> Items.IRON_NUGGET;
            case 1 -> Items.GOLD_NUGGET;
            case 2 -> Items.GOLD_INGOT;
            case 3 -> Items.GOLD_BLOCK;
            case 4 -> Items.DIAMOND_BLOCK;
            case 5 -> Items.EMERALD_BLOCK;
            default -> Items.NETHERITE_BLOCK;
        };
        this.setSlot(47, GuiElementBuilder.from(new ItemStack(stepIcon))
                .setName(Component.literal(KyoLang.tr(this.player, "gui.ah.sell.btn_step", "{step}", stepStr))
                        .withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD))
                .addLoreLine(Component.literal(KyoLang.tr(this.player, "gui.ah.sell.btn_step_lore1")).withStyle(ChatFormatting.GRAY))
                .addLoreLine(Component.literal(KyoLang.tr(this.player, "gui.ah.sell.btn_step_lore2")).withStyle(ChatFormatting.AQUA))
                .setCallback((index, type, action, gui) -> {
                    stepIndex = (stepIndex + 1) % PRICE_STEPS_HAO.length;
                    this.player.level().playSound(null, this.player.blockPosition(), SoundEvents.UI_BUTTON_CLICK.value(), SoundSource.PLAYERS, 0.5f, 1.1f);
                    renderPage();
                }));

        if (!this.draftItem.isEmpty()) {
            this.setSlot(48, GuiElementBuilder.from(this.draftItem.copy())
                    .glow(true)
                    .addLoreLine(Component.empty())
                    .addLoreLine(Component.literal(KyoLang.tr(this.player, "gui.ah.sell.draft_header"))
                            .withStyle(ChatFormatting.AQUA, ChatFormatting.BOLD))
                    .addLoreLine(KyoLang.formatComponents(
                            this.player, "gui.ah.lore.price",
                            Map.of("{money}", formatMoney(this.draftPriceHao))
                    ).withStyle(ChatFormatting.GRAY))
                    .addLoreLine(Component.literal(KyoLang.tr(this.player, "gui.ah.sell.draft_hint_price", "{step}", stepStr))
                            .withStyle(ChatFormatting.YELLOW))
                    .setCallback((index, type, action, gui) -> {
                        if (!this.player.containerMenu.getCarried().isEmpty()) return;
                        if (!type.isLeft && !type.isRight) return;
                        long delta = getCurrentStepHao() * (type.shift ? 10L : 1L);
                        this.draftPriceHao = safeAdjustPrice(this.draftPriceHao, delta, type.isLeft);
                        this.player.level().playSound(null, this.player.blockPosition(), SoundEvents.UI_BUTTON_CLICK.value(), SoundSource.PLAYERS, 0.5f, type.isLeft ? 1.2f : 0.9f);
                        renderPage();
                    }));

            this.setSlot(50, GuiElementBuilder.from(new ItemStack(Items.EMERALD_BLOCK))
                    .glow(true)
                    .setName(Component.literal(KyoLang.tr(this.player, "gui.ah.sell.btn_confirm"))
                            .withStyle(ChatFormatting.GREEN, ChatFormatting.BOLD))
                    .addLoreLine(KyoLang.formatComponents(
                            this.player, "gui.ah.sell.btn_confirm_lore1",
                            Map.of("{money}", formatMoney(this.draftPriceHao))
                    ).withStyle(ChatFormatting.GRAY))
                    .addLoreLine(Component.literal(KyoLang.tr(this.player, "gui.ah.sell.btn_confirm_lore2"))
                            .withStyle(ChatFormatting.DARK_GRAY))
                    .setCallback((index, type, action, gui) -> {
                        if (!this.player.containerMenu.getCarried().isEmpty()) return;
                        publishDraftItem();
                    }));

            this.setSlot(52, GuiElementBuilder.from(new ItemStack(Items.BARRIER))
                    .setName(Component.literal(KyoLang.tr(this.player, "gui.ah.sell.btn_cancel"))
                            .withStyle(ChatFormatting.RED, ChatFormatting.BOLD))
                    .addLoreLine(Component.literal(KyoLang.tr(this.player, "gui.ah.sell.btn_cancel_lore"))
                            .withStyle(ChatFormatting.GRAY))
                    .setCallback((index, type, action, gui) -> {
                        if (!this.player.containerMenu.getCarried().isEmpty()) return;
                        clearDraft(true);
                        renderPage();
                    }));
        } else {
            this.setSlot(48, GuiElementBuilder.from(new ItemStack(Items.GLASS_PANE))
                    .setName(Component.literal(KyoLang.tr(this.player, "gui.ah.sell.draft_empty_name"))
                            .withStyle(ChatFormatting.GRAY))
                    .addLoreLine(Component.literal(KyoLang.tr(this.player, "gui.ah.sell.draft_empty_lore"))
                            .withStyle(ChatFormatting.DARK_GRAY)));
        }

        this.setSlot(49, GuiElementBuilder.from(new ItemStack(stallMode.icon))
                .setName(Component.literal(KyoLang.tr(this.player, "gui.ah.sell.btn_mode", "{mode}", modeText))
                        .withStyle(stallMode.color, ChatFormatting.BOLD))
                .addLoreLine(Component.literal(KyoLang.tr(this.player, "gui.ah.sell.btn_mode_lore")).withStyle(ChatFormatting.GRAY))
                .setCallback((index, type, action, gui) -> {
                    stallMode = stallMode.next();
                    this.player.level().playSound(null, this.player.blockPosition(), SoundEvents.UI_BUTTON_CLICK.value(), SoundSource.PLAYERS, 0.5f, 1.0f);
                    renderPage();
                }));

        this.setSlot(51, GuiElementBuilder.from(new ItemStack(Items.PAPER))
                .setName(Component.literal(KyoLang.tr(this.player, "gui.ah.sell.guide_title"))
                        .withStyle(ChatFormatting.WHITE, ChatFormatting.BOLD))
                .addLoreLine(Component.empty())
                .addLoreLine(Component.literal(KyoLang.tr(this.player, "gui.ah.sell.guide_line1", "{step}", stepStr)).withStyle(ChatFormatting.GREEN))
                .addLoreLine(Component.literal(KyoLang.tr(this.player, "gui.ah.sell.guide_line2", "{step}", stepStr)).withStyle(ChatFormatting.AQUA))
                .addLoreLine(Component.literal(KyoLang.tr(this.player, "gui.ah.sell.guide_line3")).withStyle(ChatFormatting.GRAY)));

        this.setSlot(53, GuiElementBuilder.from(new ItemStack(myMailCount > 0 ? Items.ENDER_CHEST : Items.CHEST))
                .glow(myMailCount > 0)
                .setName(Component.literal(KyoLang.tr(this.player, "gui.ah.btn.mailbox", "{count}", String.valueOf(myMailCount)))
                        .withStyle(myMailCount > 0 ? ChatFormatting.LIGHT_PURPLE : ChatFormatting.GRAY, ChatFormatting.BOLD))
                .addLoreLine(Component.literal(KyoLang.tr(this.player, "gui.ah.btn.mailbox_lore")).withStyle(ChatFormatting.GRAY))
                .addLoreLine(Component.literal(KyoLang.tr(this.player, "gui.ah.btn.mailbox_warn")).withStyle(ChatFormatting.RED))
                .setCallback((index, type, action, gui) -> switchView(ViewMode.MAILBOX)));
    }

    private void handleMyListingClick(UUID listingId, ClickType type, ContainerInput action) {
        KyoMarketState marketState = KyoMarketState.getServerState(this.player.level().getServer());
        MarketItem current = marketState.findListingById(listingId);
        if (current == null || current.isExpired() || !current.getSellerUuid().equals(this.player.getUUID())) {
            renderPage();
            return;
        }

        if (stallMode == StallClickMode.RECLAIM || type.isMiddle || action == ContainerInput.THROW) {
            reclaimItem(listingId);
            return;
        }

        if (!type.isLeft && !type.isRight) return;

        long oldPriceHao = current.getPrice();
        long delta = getCurrentStepHao() * (type.shift ? 10L : 1L);
        long updatedPrice = safeAdjustPrice(oldPriceHao, delta, type.isLeft);

        if (marketState.updateListingPrice(listingId, this.player.getUUID(), updatedPrice)) {
            if (updatedPrice != oldPriceHao) {
                KyoEconomyAuditLog.logMarket(
                        "AH_PRICE_EDIT",
                        "id=" + listingId
                                + " owner=" + this.player.getUUID() + "(" + this.player.getScoreboardName() + ")"
                                + " oldHao=" + oldPriceHao + " newHao=" + updatedPrice
                );
            }
            this.player.level().playSound(null, this.player.blockPosition(), SoundEvents.UI_BUTTON_CLICK.value(), SoundSource.PLAYERS, 0.5f, type.isLeft ? 1.2f : 0.9f);
        }
        renderPage();
    }

    private void renderMailboxPage() {
        KyoMarketState marketState = KyoMarketState.getServerState(this.player.level().getServer());
        marketState.processExpiredListings(this.player.level().getServer());
        List<MarketItem> myMail = marketState.getPlayerMail(this.player.getUUID());

        this.setTitle(Component.literal(KyoLang.tr(
                this.player, "gui.ah.mail.title",
                "{count}", String.valueOf(myMail.size())
        )).withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD));

        int maxPages = Math.max(1, (int) Math.ceil((double) myMail.size() / ITEMS_PER_PAGE));
        if (currentPage >= maxPages) currentPage = maxPages - 1;
        if (currentPage < 0) currentPage = 0;

        int startIndex = currentPage * ITEMS_PER_PAGE;
        int endIndex = Math.min(startIndex + ITEMS_PER_PAGE, myMail.size());

        for (int i = startIndex; i < endIndex; i++) {
            MarketItem mailItem = myMail.get(i);
            final UUID mailId = mailItem.getId();
            final Component mailHoverName = mailItem.getItemStack().getHoverName().copy();
            long mailRemainingMs = mailItem.getMailRemainingMillis();
            boolean urgent = mailRemainingMs < (24L * 60L * 60L * 1000L);

            Component countdownComp = urgent
                    ? Component.literal(formatRemainingTime(mailRemainingMs)).withStyle(ChatFormatting.RED, ChatFormatting.BOLD)
                    : Component.literal(formatRemainingTime(mailRemainingMs)).withStyle(ChatFormatting.GOLD);

            GuiElementBuilder builder = GuiElementBuilder.from(mailItem.getItemStack().copy())
                    .addLoreLine(Component.empty())
                    .addLoreLine(Component.literal(KyoLang.tr(this.player, "gui.ah.mail.expired_note")).withStyle(ChatFormatting.YELLOW))
                    .addLoreLine(KyoLang.formatComponents(
                            this.player, "gui.ah.lore.price",
                            Map.of("{money}", formatMoney(mailItem.getPrice()))
                    ).withStyle(ChatFormatting.GRAY))
                    .addLoreLine(KyoLang.formatComponents(
                            this.player, "gui.ah.mail.vanish_in",
                            Map.of("{time}", countdownComp)
                    ).withStyle(ChatFormatting.GRAY))
                    .addLoreLine(Component.empty())
                    .addLoreLine(Component.literal(KyoLang.tr(this.player, "gui.ah.mail.click_claim")).withStyle(ChatFormatting.GREEN))
                    .setCallback((index, type, action, gui) -> {
                        KyoMarketState.ClaimResult res = marketState.claimMailItemWithResult(this.player, mailId);
                        switch (res) {
                            case CLAIMED -> {
                                this.player.sendSystemMessage(KyoLang.formatComponents(
                                        this.player, "gui.ah.mail.claimed_one",
                                        Map.of("{item}", mailHoverName)
                                ).withStyle(ChatFormatting.GREEN));
                                this.player.level().playSound(null, this.player.blockPosition(), SoundEvents.EXPERIENCE_ORB_PICKUP, SoundSource.PLAYERS, 0.8f, 1.1f);
                            }
                            case INVENTORY_FULL -> {
                                this.player.sendSystemMessage(Component.literal(KyoLang.tr(this.player, "gui.ah.mail.inventory_full"))
                                        .withStyle(ChatFormatting.RED));
                                this.player.level().playSound(null, this.player.blockPosition(), SoundEvents.VILLAGER_NO, SoundSource.PLAYERS, 0.8f, 1.0f);
                            }
                            case EXPIRED_OR_MISSING -> {
                                this.player.sendSystemMessage(KyoLang.formatComponents(
                                        this.player, "gui.ah.mail.permanently_lost",
                                        Map.of("{item}", mailHoverName)
                                ).withStyle(ChatFormatting.RED));
                                this.player.level().playSound(null, this.player.blockPosition(), SoundEvents.VILLAGER_NO, SoundSource.PLAYERS, 0.8f, 1.0f);
                            }
                        }
                        renderPage();
                    });
            this.setSlot(i - startIndex, builder);
        }

        for (int slot = 45; slot < 54; slot++) {
            this.setSlot(slot, GuiElementBuilder.from(new ItemStack(Items.GLASS_PANE)).setName(Component.empty()));
        }

        this.setSlot(45, GuiElementBuilder.from(new ItemStack(Items.OAK_DOOR))
                .setName(Component.literal(KyoLang.tr(this.player, "gui.ah.btn.back_hub")).withStyle(ChatFormatting.YELLOW, ChatFormatting.BOLD))
                .setCallback((index, type, action, gui) -> switchView(ViewMode.HUB)));

        if (currentPage > 0) {
            this.setSlot(46, GuiElementBuilder.from(new ItemStack(Items.ARROW))
                    .setName(Component.literal(KyoLang.tr(this.player, "gui.common.prev_page")).withStyle(ChatFormatting.YELLOW))
                    .setCallback((index, type, action, gui) -> {
                        currentPage--;
                        this.player.level().playSound(null, this.player.blockPosition(), SoundEvents.UI_BUTTON_CLICK.value(), SoundSource.PLAYERS, 0.5f, 1.0f);
                        renderPage();
                    }));
        }

        this.setSlot(48, GuiElementBuilder.from(new ItemStack(Items.CLOCK))
                .glow(!myMail.isEmpty())
                .setName(Component.literal(KyoLang.tr(this.player, "gui.ah.mail.warning_title"))
                        .withStyle(ChatFormatting.RED, ChatFormatting.BOLD))
                .addLoreLine(Component.literal(KyoLang.tr(this.player, "gui.ah.mail.warning_line1")).withStyle(ChatFormatting.YELLOW))
                .addLoreLine(Component.literal(KyoLang.tr(this.player, "gui.ah.mail.warning_line2")).withStyle(ChatFormatting.GRAY)));

        this.setSlot(49, GuiElementBuilder.from(new ItemStack(Items.PAPER))
                .setName(Component.literal(KyoLang.tr(
                        this.player, "gui.common.page_info",
                        "{page}", String.valueOf(currentPage + 1),
                        "{total}", String.valueOf(maxPages)
                )).withStyle(ChatFormatting.WHITE)));

        if (!myMail.isEmpty()) {
            this.setSlot(51, GuiElementBuilder.from(new ItemStack(Items.HOPPER_MINECART))
                    .glow(true)
                    .setName(Component.literal(KyoLang.tr(this.player, "gui.ah.mail.btn_claim_all", "{count}", String.valueOf(myMail.size())))
                            .withStyle(ChatFormatting.GREEN, ChatFormatting.BOLD))
                    .setCallback((index, type, action, gui) -> {
                        KyoMarketState.ClaimAllResult result = marketState.claimAllMailWithResult(this.player);
                        if (result.claimedCount() > 0 && result.skippedFullCount() == 0) {
                            this.player.sendSystemMessage(Component.literal(KyoLang.tr(
                                    this.player, "gui.ah.mail.claimed_all",
                                    "{count}", String.valueOf(result.claimedCount())
                            )).withStyle(ChatFormatting.GREEN));
                            this.player.level().playSound(null, this.player.blockPosition(), SoundEvents.PLAYER_LEVELUP, SoundSource.PLAYERS, 0.7f, 1.1f);
                        } else if (result.claimedCount() > 0 && result.skippedFullCount() > 0) {
                            this.player.sendSystemMessage(Component.literal(KyoLang.tr(
                                    this.player, "gui.ah.mail.claimed_all_partial",
                                    "{claimed}", String.valueOf(result.claimedCount()),
                                    "{skipped}", String.valueOf(result.skippedFullCount())
                            )).withStyle(ChatFormatting.YELLOW));
                            this.player.level().playSound(null, this.player.blockPosition(), SoundEvents.EXPERIENCE_ORB_PICKUP, SoundSource.PLAYERS, 0.7f, 1.0f);
                        } else if (result.skippedFullCount() > 0) {
                            this.player.sendSystemMessage(Component.literal(KyoLang.tr(this.player, "gui.ah.mail.inventory_full"))
                                    .withStyle(ChatFormatting.RED));
                            this.player.level().playSound(null, this.player.blockPosition(), SoundEvents.VILLAGER_NO, SoundSource.PLAYERS, 0.8f, 1.0f);
                        }
                        renderPage();
                    }));
        }

        if (currentPage < maxPages - 1) {
            this.setSlot(53, GuiElementBuilder.from(new ItemStack(Items.ARROW))
                    .setName(Component.literal(KyoLang.tr(this.player, "gui.common.next_page")).withStyle(ChatFormatting.YELLOW))
                    .setCallback((index, type, action, gui) -> {
                        currentPage++;
                        this.player.level().playSound(null, this.player.blockPosition(), SoundEvents.UI_BUTTON_CLICK.value(), SoundSource.PLAYERS, 0.5f, 1.0f);
                        renderPage();
                    }));
        }
    }

    @Override
    public boolean onAnyClick(int index, ClickType type, ContainerInput action) {
        if (index < 0) return super.onAnyClick(index, type, action);

        if (viewMode == ViewMode.SELL) {
            ItemStack carried = this.player.containerMenu.getCarried();

            if (index < ITEMS_PER_PAGE && !carried.isEmpty()) {
                if (!canStageDraftNow()) {
                    return true;
                }
                ItemStack toPlace = carried.copy();
                int placedSlot = findEmptyMainInventorySlot();
                if (placedSlot >= 0) {
                    this.player.getInventory().setItem(placedSlot, toPlace);
                    this.player.getInventory().setChanged();
                    this.player.containerMenu.setCarried(ItemStack.EMPTY);
                    stageDraft(placedSlot, toPlace.copy());
                } else {
                    ItemStack remaining = toPlace.copy();
                    this.player.getInventory().add(remaining);
                    this.player.getInventory().setChanged();
                    if (remaining.isEmpty()) {
                        this.player.containerMenu.setCarried(ItemStack.EMPTY);
                        stageDraft(-1, toPlace.copy());
                    } else {
                        this.player.containerMenu.setCarried(remaining);
                        this.player.sendSystemMessage(Component.literal(KyoLang.tr(this.player, "gui.ah.sell.draft_no_space"))
                                .withStyle(ChatFormatting.RED));
                        this.player.level().playSound(null, this.player.blockPosition(), SoundEvents.VILLAGER_NO, SoundSource.PLAYERS, 0.8f, 1.0f);
                    }
                }
                return true;
            }

            if (index >= this.getSize() && carried.isEmpty() && type.shift) {
                try {
                    Slot invSlot = this.player.containerMenu.getSlot(index);
                    ItemStack stackInSlot = invSlot.getItem();
                    if (!stackInSlot.isEmpty()) {
                        if (!canStageDraftNow()) {
                            return true;
                        }
                        int rel = index - this.getSize();
                        int invIdx = (rel < 27) ? (rel + 9) : (rel - 27);
                        int matchedSlot = -1;
                        if (invIdx >= 0 && invIdx < 36) {
                            ItemStack realInvStack = this.player.getInventory().getItem(invIdx);
                            if (!realInvStack.isEmpty()
                                    && realInvStack.getCount() == stackInSlot.getCount()
                                    && ItemStack.isSameItemSameComponents(realInvStack, stackInSlot)) {
                                matchedSlot = invIdx;
                            }
                        }
                        stageDraft(matchedSlot, stackInSlot.copy());
                        return true;
                    }
                } catch (Exception ignored) {
                }
            }
        }

        return super.onAnyClick(index, type, action);
    }

    private int findEmptyMainInventorySlot() {
        var inv = this.player.getInventory();
        int mainSize = Math.min(36, inv.getContainerSize());
        for (int i = 0; i < mainSize; i++) {
            if (inv.getItem(i).isEmpty()) {
                return i;
            }
        }
        return -1;
    }

    private boolean canStageDraftNow() {
        if (!this.draftItem.isEmpty()) {
            this.player.sendSystemMessage(Component.literal(KyoLang.tr(this.player, "gui.ah.sell.draft_exists"))
                    .withStyle(ChatFormatting.RED));
            this.player.level().playSound(null, this.player.blockPosition(), SoundEvents.VILLAGER_NO, SoundSource.PLAYERS, 0.8f, 1.0f);
            return false;
        }

        KyoMarketState marketState = KyoMarketState.getServerState(this.player.level().getServer());
        marketState.processExpiredListings(this.player.level().getServer());

        int activeCount = marketState.countActiveListings(this.player.getUUID());
        if (activeCount >= KyoMarketState.MAX_LISTINGS_PER_PLAYER) {
            this.player.sendSystemMessage(Component.literal(KyoLang.tr(
                    this.player, "cmd.ah.error.max_listings",
                    "{max}", String.valueOf(KyoMarketState.MAX_LISTINGS_PER_PLAYER)
            )).withStyle(ChatFormatting.RED));
            this.player.level().playSound(null, this.player.blockPosition(), SoundEvents.VILLAGER_NO, SoundSource.PLAYERS, 0.8f, 1.0f);
            return false;
        }
        return true;
    }

    private void stageDraft(int invSlotIndex, ItemStack snapshot) {
        this.draftItem = snapshot.copy();
        this.draftInventorySlot = invSlotIndex;
        this.draftPriceHao = Math.max(10L, getCurrentStepHao());

        this.player.sendSystemMessage(KyoLang.formatComponents(
                this.player, "gui.ah.sell.draft_staged",
                Map.of(
                        "{item}", this.draftItem.getHoverName(),
                        "{money}", formatMoney(this.draftPriceHao)
                )
        ).withStyle(ChatFormatting.AQUA));
        this.player.level().playSound(null, this.player.blockPosition(), SoundEvents.UI_BUTTON_CLICK.value(), SoundSource.PLAYERS, 0.7f, 1.2f);
        renderPage();
    }

    private void publishDraftItem() {
        if (this.draftItem.isEmpty()) return;

        MinecraftServer server = this.player.level().getServer();
        KyoMarketState marketState = KyoMarketState.getServerState(server);
        marketState.processExpiredListings(server);

        int activeCount = marketState.countActiveListings(this.player.getUUID());
        if (activeCount >= KyoMarketState.MAX_LISTINGS_PER_PLAYER) {
            this.player.sendSystemMessage(Component.literal(KyoLang.tr(
                    this.player, "cmd.ah.error.max_listings",
                    "{max}", String.valueOf(KyoMarketState.MAX_LISTINGS_PER_PLAYER)
            )).withStyle(ChatFormatting.RED));
            this.player.level().playSound(null, this.player.blockPosition(), SoundEvents.VILLAGER_NO, SoundSource.PLAYERS, 0.8f, 1.0f);
            renderPage();
            return;
        }

        ItemStack stackToList = this.draftItem.copy();
        int preferredSlot = this.draftInventorySlot;
        long finalPriceHao = Math.max(10L, Math.min(MAX_PRICE_HAO, this.draftPriceHao));
        this.draftItem = ItemStack.EMPTY;
        this.draftInventorySlot = -1;
        this.draftPriceHao = 0L;

        if (!consumeStackFromInventory(preferredSlot, stackToList)) {
            this.player.sendSystemMessage(KyoLang.formatComponents(
                    this.player, "gui.ah.sell.draft_missing",
                    Map.of("{item}", stackToList.getHoverName())
            ).withStyle(ChatFormatting.RED));
            this.player.level().playSound(null, this.player.blockPosition(), SoundEvents.VILLAGER_NO, SoundSource.PLAYERS, 0.8f, 1.0f);
            renderPage();
            return;
        }

        MarketItem listing = new MarketItem(
                UUID.randomUUID(),
                this.player.getUUID(),
                this.player.getScoreboardName(),
                stackToList,
                finalPriceHao
        );
        marketState.addListing(listing);

        KyoEconomyAuditLog.logMarket(
                "AH_LIST",
                "id=" + listing.getId()
                        + " seller=" + this.player.getUUID() + "(" + this.player.getScoreboardName() + ")"
                        + " item=" + describeItem(stackToList)
                        + " priceHao=" + finalPriceHao
        );

        this.player.sendSystemMessage(KyoLang.trWithItem(
                this.player, "cmd.ah.sell.success",
                stackToList.getHoverName(),
                "{money}", KyoLang.formatMoney(this.player, finalPriceHao),
                "{used}", String.valueOf(activeCount + 1),
                "{max}", String.valueOf(KyoMarketState.MAX_LISTINGS_PER_PLAYER)
        ).copy().withStyle(ChatFormatting.GREEN));
        this.player.level().playSound(null, this.player.blockPosition(), SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.PLAYERS, 0.8f, 1.1f);

        String activeAhCmd = KyoEconomyConfig.CMD_AH.getFirst();
        for (ServerPlayer recipient : server.getPlayerList().getPlayers()) {
            Component broadcastMsg = Component.empty()
                    .append(Component.literal(KyoLang.tr(recipient, "cmd.ah.sell.broadcast.prefix")).withStyle(ChatFormatting.DARK_PURPLE, ChatFormatting.BOLD))
                    .append(KyoLang.trWithItem(
                            recipient, "cmd.ah.sell.broadcast.body",
                            stackToList.getHoverName(),
                            "{player}", this.player.getScoreboardName(),
                            "{money}", KyoLang.formatMoney(recipient, finalPriceHao),
                            "{cmd}", activeAhCmd
                    ).copy().withStyle(ChatFormatting.LIGHT_PURPLE));
            recipient.sendSystemMessage(broadcastMsg);
        }

        renderPage();
    }

    private boolean consumeStackFromInventory(int preferredSlot, ItemStack template) {
        int needed = template.getCount();
        if (needed <= 0) return false;
        var inv = this.player.getInventory();
        int mainSize = Math.min(36, inv.getContainerSize());

        if (preferredSlot >= 0 && preferredSlot < mainSize) {
            ItemStack slotStack = inv.getItem(preferredSlot);
            if (!slotStack.isEmpty()
                    && ItemStack.isSameItemSameComponents(slotStack, template)
                    && slotStack.getCount() >= needed) {
                slotStack.shrink(needed);
                inv.setChanged();
                return true;
            }
        }

        int totalAvailable = 0;
        for (int i = 0; i < mainSize; i++) {
            ItemStack slotStack = inv.getItem(i);
            if (!slotStack.isEmpty() && ItemStack.isSameItemSameComponents(slotStack, template)) {
                totalAvailable += slotStack.getCount();
                if (totalAvailable >= needed) break;
            }
        }
        if (totalAvailable < needed) {
            return false;
        }

        int remaining = needed;
        for (int i = 0; i < mainSize && remaining > 0; i++) {
            ItemStack slotStack = inv.getItem(i);
            if (!slotStack.isEmpty() && ItemStack.isSameItemSameComponents(slotStack, template)) {
                int take = Math.min(remaining, slotStack.getCount());
                slotStack.shrink(take);
                remaining -= take;
            }
        }
        inv.setChanged();
        return true;
    }

    private void clearDraft(boolean sendCancelledMsg) {
        if (this.draftItem.isEmpty()) return;

        Component hoverName = this.draftItem.getHoverName().copy();
        this.draftItem = ItemStack.EMPTY;
        this.draftInventorySlot = -1;
        this.draftPriceHao = 0L;

        if (sendCancelledMsg) {
            this.player.sendSystemMessage(KyoLang.formatComponents(
                    this.player, "gui.ah.sell.draft_returned",
                    Map.of("{item}", hoverName)
            ).withStyle(ChatFormatting.YELLOW));
            this.player.level().playSound(null, this.player.blockPosition(), SoundEvents.UI_BUTTON_CLICK.value(), SoundSource.PLAYERS, 0.6f, 0.9f);
        }
    }

    private boolean matchesFilter(MarketItem listing) {
        if (filter == MarketCategoryFilter.ALL) return true;

        ItemStack stack = listing.getItemStack();
        Item item = stack.getItem();

        boolean isEquipment = stack.is(ItemTags.SWORDS) || stack.is(ItemTags.AXES) || stack.is(ItemTags.PICKAXES)
                || stack.is(ItemTags.SHOVELS) || stack.is(ItemTags.HOES) || stack.is(ItemTags.HEAD_ARMOR)
                || stack.is(ItemTags.CHEST_ARMOR) || stack.is(ItemTags.LEG_ARMOR) || stack.is(ItemTags.FOOT_ARMOR)
                || item == Items.BOW || item == Items.CROSSBOW || item == Items.SHIELD || item == Items.FISHING_ROD
                || item == Items.TRIDENT || item == Items.MACE || item == Items.ELYTRA;

        boolean isFood = stack.has(DataComponents.FOOD) || item == Items.WHEAT || item == Items.WHEAT_SEEDS
                || item == Items.BEETROOT_SEEDS || item == Items.MELON_SEEDS || item == Items.PUMPKIN_SEEDS
                || item == Items.SUGAR_CANE || item == Items.COCOA_BEANS || item == Items.NETHER_WART;

        boolean isMaterial = item == Items.RAW_IRON || item == Items.RAW_GOLD || item == Items.RAW_COPPER
                || item == Items.IRON_INGOT || item == Items.GOLD_INGOT || item == Items.COPPER_INGOT
                || item == Items.DIAMOND || item == Items.EMERALD || item == Items.NETHERITE_INGOT
                || item == Items.NETHERITE_SCRAP || item == Items.COAL || item == Items.CHARCOAL
                || item == Items.FLINT || item == Items.REDSTONE || item == Items.LAPIS_LAZULI
                || item == Items.QUARTZ || item == Items.AMETHYST_SHARD || item == Items.STICK
                || item == Items.LEATHER || item == Items.FEATHER || item == Items.CLAY_BALL
                || item == Items.ROTTEN_FLESH || item == Items.BONE || item == Items.GUNPOWDER
                || item == Items.STRING || item == Items.SPIDER_EYE || item == Items.ENDER_PEARL
                || item == Items.BLAZE_ROD || item == Items.SLIME_BALL || item == Items.GHAST_TEAR
                || item == Items.PHANTOM_MEMBRANE || item == Items.BREEZE_ROD;

        boolean isBlock = item instanceof BlockItem;

        return switch (filter) {
            case EQUIPMENT -> isEquipment;
            case FOOD -> isFood;
            case MATERIALS -> isMaterial;
            case BLOCKS -> isBlock;
            case SPECIAL -> !isEquipment && !isFood && !isMaterial && !isBlock;
            default -> true;
        };
    }

    private void buyItem(UUID listingId, long expectedPriceHao) {
        MinecraftServer server = this.player.level().getServer();
        KyoMarketState marketState = KyoMarketState.getServerState(server);
        MarketItem current = marketState.findListingById(listingId);

        if (current == null || current.isExpired()) {
            this.player.sendSystemMessage(Component.literal(KyoLang.tr(this.player, "gui.ah.buy.already_sold")).withStyle(ChatFormatting.RED));
            this.player.level().playSound(null, this.player.blockPosition(), SoundEvents.VILLAGER_NO, SoundSource.PLAYERS, 1.0f, 1.0f);
            renderPage();
            return;
        }

        if (current.getSellerUuid().equals(this.player.getUUID())) {
            renderPage();
            return;
        }

        long actualPriceHao = current.getPrice();
        if (actualPriceHao <= 0L || actualPriceHao != expectedPriceHao) {
            this.player.sendSystemMessage(KyoLang.formatComponents(
                    this.player, "gui.ah.buy.price_changed",
                    Map.of(
                            "{old}", formatMoney(expectedPriceHao),
                            "{new}", formatMoney(actualPriceHao)
                    )
            ).withStyle(ChatFormatting.RED));
            this.player.level().playSound(null, this.player.blockPosition(), SoundEvents.VILLAGER_NO, SoundSource.PLAYERS, 1.0f, 1.0f);
            renderPage();
            return;
        }

        if (!KyoMarketState.canFitEntireStack(this.player, current.getItemStack())) {
            this.player.sendSystemMessage(Component.literal(KyoLang.tr(this.player, "gui.ah.buy.inventory_full"))
                    .withStyle(ChatFormatting.RED));
            this.player.level().playSound(null, this.player.blockPosition(), SoundEvents.VILLAGER_NO, SoundSource.PLAYERS, 1.0f, 1.0f);
            return;
        }

        long taxInHao = computeMarketTaxHao(actualPriceHao);
        long realReceiveInHao = actualPriceHao - taxInHao;

        KyoEconomyState economyState = KyoEconomyState.getServerState(server);
        long buyerBefore = economyState.getBalance(this.player.getUUID());
        if (buyerBefore < actualPriceHao) {
            this.player.sendSystemMessage(KyoLang.formatComponents(
                    this.player, "gui.ah.buy.not_enough",
                    Map.of("{money}", formatMoney(actualPriceHao))
            ).withStyle(ChatFormatting.RED));
            this.player.level().playSound(null, this.player.blockPosition(), SoundEvents.VILLAGER_NO, SoundSource.PLAYERS, 1.0f, 1.0f);
            return;
        }

        UUID sellerUuid = current.getSellerUuid();
        long sellerBefore = economyState.getBalance(sellerUuid);
        if (Long.MAX_VALUE - sellerBefore < realReceiveInHao) {
            this.player.sendSystemMessage(Component.literal(KyoLang.tr(this.player, "gui.ah.buy.seller_balance_full"))
                    .withStyle(ChatFormatting.RED));
            this.player.level().playSound(null, this.player.blockPosition(), SoundEvents.VILLAGER_NO, SoundSource.PLAYERS, 1.0f, 1.0f);
            KyoEconomyAuditLog.logRejected(
                    "AH_BUY_SELLER_OVERFLOW", sellerUuid,
                    "buyer=" + this.player.getUUID() + " listingId=" + listingId + " priceHao=" + actualPriceHao
            );
            return;
        }

        ItemStack purchasedCopy = current.getItemStack().copy();
        String sellerNameSnapshot = current.getSellerName();
        if (!marketState.removeListing(listingId)) {
            this.player.sendSystemMessage(Component.literal(KyoLang.tr(this.player, "gui.ah.buy.already_sold")).withStyle(ChatFormatting.RED));
            this.player.level().playSound(null, this.player.blockPosition(), SoundEvents.VILLAGER_NO, SoundSource.PLAYERS, 1.0f, 1.0f);
            renderPage();
            return;
        }

        if (!economyState.removeBalance(this.player.getUUID(), actualPriceHao)) {
            marketState.addListing(current);
            this.player.sendSystemMessage(KyoLang.formatComponents(
                    this.player, "gui.ah.buy.not_enough",
                    Map.of("{money}", formatMoney(actualPriceHao))
            ).withStyle(ChatFormatting.RED));
            this.player.level().playSound(null, this.player.blockPosition(), SoundEvents.VILLAGER_NO, SoundSource.PLAYERS, 1.0f, 1.0f);
            renderPage();
            return;
        }

        economyState.addBalance(sellerUuid, realReceiveInHao);
        long buyerAfter = economyState.getBalance(this.player.getUUID());
        long sellerAfter = economyState.getBalance(sellerUuid);
        this.player.getInventory().add(purchasedCopy.copy());

        ServerPlayer seller = server.getPlayerList().getPlayer(sellerUuid);
        String sellerLogName = seller != null ? seller.getScoreboardName() : (!sellerNameSnapshot.isEmpty() ? sellerNameSnapshot : "offline");

        KyoEconomyAuditLog.logTransfer(
                "AH_BUY",
                this.player.getUUID(), this.player.getScoreboardName(), buyerBefore, buyerAfter,
                sellerUuid, sellerLogName, sellerBefore, sellerAfter,
                actualPriceHao
        );
        KyoEconomyAuditLog.logMarket(
                "AH_BUY_DETAIL",
                "id=" + listingId + " item=" + describeItem(purchasedCopy)
                        + " priceHao=" + actualPriceHao + " taxHao=" + taxInHao + " netHao=" + realReceiveInHao
                        + " sellerOnline=" + (seller != null)
        );

        this.player.sendSystemMessage(KyoLang.formatComponents(
                this.player, "gui.ah.buy.success_buyer",
                Map.of(
                        "{item}", purchasedCopy.getHoverName(),
                        "{money}", formatMoney(actualPriceHao)
                )
        ).withStyle(ChatFormatting.GREEN));
        this.player.level().playSound(null, this.player.blockPosition(), SoundEvents.EXPERIENCE_ORB_PICKUP, SoundSource.PLAYERS, 1.0f, 1.0f);

        if (seller != null) {
            Component sellerMsg = Component.empty()
                    .append(Component.literal(KyoLang.tr(seller, "gui.ah.broadcast.prefix")).withStyle(ChatFormatting.DARK_PURPLE, ChatFormatting.BOLD))
                    .append(KyoLang.formatComponents(
                            seller, "gui.ah.buy.success_seller",
                            Map.of(
                                    "{item}", purchasedCopy.getHoverName(),
                                    "{money}", KyoLang.formatMoneyComponent(seller, actualPriceHao),
                                    "{net_money}", KyoLang.formatMoneyComponent(seller, realReceiveInHao)
                            )
                    ).withStyle(ChatFormatting.GREEN));
            seller.sendSystemMessage(sellerMsg);
            seller.level().playSound(null, seller.blockPosition(), SoundEvents.EXPERIENCE_ORB_PICKUP, SoundSource.PLAYERS, 1.0f, 1.0f);
        } else {
            marketState.recordOfflineSale(sellerUuid, realReceiveInHao);
        }

        renderPage();
    }

    private void reclaimItem(UUID listingId) {
        KyoMarketState marketState = KyoMarketState.getServerState(this.player.level().getServer());
        MarketItem current = marketState.findListingById(listingId);
        if (current == null || !current.getSellerUuid().equals(this.player.getUUID())) {
            renderPage();
            return;
        }

        if (!KyoMarketState.canFitEntireStack(this.player, current.getItemStack())) {
            this.player.sendSystemMessage(Component.literal(KyoLang.tr(this.player, "gui.ah.reclaim.inventory_full"))
                    .withStyle(ChatFormatting.RED));
            this.player.level().playSound(null, this.player.blockPosition(), SoundEvents.VILLAGER_NO, SoundSource.PLAYERS, 0.8f, 1.0f);
            return;
        }

        ItemStack reclaimedCopy = current.getItemStack().copy();
        long priceSnapshot = current.getPrice();
        if (!marketState.removeListing(listingId)) {
            renderPage();
            return;
        }

        this.player.getInventory().add(reclaimedCopy.copy());
        KyoEconomyAuditLog.logMarket(
                "AH_RECLAIM",
                "id=" + listingId
                        + " owner=" + this.player.getUUID() + "(" + this.player.getScoreboardName() + ")"
                        + " item=" + describeItem(reclaimedCopy)
                        + " priceHao=" + priceSnapshot
        );

        this.player.sendSystemMessage(KyoLang.formatComponents(
                this.player, "gui.ah.reclaim.success",
                Map.of("{item}", reclaimedCopy.getHoverName())
        ).withStyle(ChatFormatting.YELLOW));
        this.player.level().playSound(null, this.player.blockPosition(), SoundEvents.EXPERIENCE_ORB_PICKUP, SoundSource.PLAYERS, 0.7f, 1.0f);
        renderPage();
    }
}