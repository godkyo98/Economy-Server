package kyoeconomy.gui;

import eu.pb4.sgui.api.elements.GuiElementBuilder;
import eu.pb4.sgui.api.gui.SimpleGui;
import kyoeconomy.audit.KyoEconomyAuditLog;
import kyoeconomy.config.ShopConfigManager;
import kyoeconomy.data.KyoEconomyState;
import kyoeconomy.data.KyoMarketState;
import kyoeconomy.data.ShopItem;
import kyoeconomy.lang.KyoLang;
import net.minecraft.ChatFormatting;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.BundleContents;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.ItemEnchantments;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

public class KyoShopGui extends SimpleGui {

  private int currentPage = 0;
  private static final int ITEMS_PER_PAGE = 45;
  private static final double SELL_RATIO = 0.10; // Tỉ lệ thu mua 10% từ giá sàn
  private static final double MIN_DURABILITY_FOR_BONUS = 0.20; // Dưới 20% độ bền sẽ không tính thưởng phù phép

  private String currentCategory = "";

  public KyoShopGui(ServerPlayer player) {
    super(MenuType.GENERIC_9x3, player, false);
    renderMenu();
  }

  public KyoShopGui(ServerPlayer player, String categoryId) {
    super(MenuType.GENERIC_9x6, player, false);
    this.currentCategory = categoryId;
    this.currentPage = 0;
    renderPage();
  }

  private static String describeItem(ItemStack stack) {
    if (stack == null || stack.isEmpty()) return "minecraft:air x0";
    return BuiltInRegistries.ITEM.getKey(stack.getItem()) + " x" + stack.getCount();
  }

  private static long safeMultiplyAdd(long baseUnitHao, long enchantBonusPerUnit, int count) {
    if (count <= 0) return 0L;
    try {
      long baseTotal = Math.multiplyExact(Math.max(0L, baseUnitHao), count);
      long bonusTotal = Math.multiplyExact(Math.max(0L, enchantBonusPerUnit), count);
      return Math.addExact(baseTotal, bonusTotal);
    } catch (ArithmeticException e) {
      return -1L;
    }
  }

  /**
   * Nhận diện vật phẩm custom (đổi tên, Polymer, cá hiếm KyoFishing, Lore/NBT)
   * hoặc hộp/túi đang chứa đồ (Shulker Box, Bundle) để chặn bán nhầm.
   */
  private static boolean isCustomOrProtectedItem(ItemStack stack) {
    if (stack == null || stack.isEmpty()) {
      return false;
    }
    if (stack.has(DataComponents.CUSTOM_NAME)
            || stack.has(DataComponents.CUSTOM_DATA)
            || stack.has(DataComponents.CUSTOM_MODEL_DATA)) {
      return true;
    }
    Component defaultItemName = new ItemStack(stack.getItem()).get(DataComponents.ITEM_NAME);
    Component actualItemName = stack.get(DataComponents.ITEM_NAME);
    if (!Objects.equals(defaultItemName, actualItemName)) {
      return true;
    }
    ItemLore lore = stack.get(DataComponents.LORE);
    if (lore != null && !lore.lines().isEmpty()) {
      return true;
    }
    if (stack.has(DataComponents.CONTAINER)) {
      ItemContainerContents container = stack.get(DataComponents.CONTAINER);
      if (container != null && container.nonEmptyItems().iterator().hasNext()) {
        return true;
      }
    }
    if (stack.has(DataComponents.BUNDLE_CONTENTS)) {
      BundleContents bundle = stack.get(DataComponents.BUNDLE_CONTENTS);
      if (bundle != null && !bundle.isEmpty()) {
        return true;
      }
    }
    return false;
  }

  private void renderMenu() {
    this.setTitle(Component.literal(KyoLang.tr(this.player, "gui.shop.menu.title")).withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD));
    for (int i = 0; i < this.getSize(); i++) {
      this.clearSlot(i);
    }

    this.setSlot(10, GuiElementBuilder.from(new ItemStack(Items.OAK_LOG))
            .setName(Component.literal(KyoLang.tr(this.player, "gui.shop.menu.blocks.name")).withStyle(ChatFormatting.AQUA, ChatFormatting.BOLD))
            .addLoreLine(Component.literal(KyoLang.tr(this.player, "gui.shop.menu.blocks.lore")).withStyle(ChatFormatting.GRAY))
            .setCallback((idx, t, act, gui) -> openCategoryTab("blocks")));

    this.setSlot(11, GuiElementBuilder.from(new ItemStack(Items.BREAD))
            .setName(Component.literal(KyoLang.tr(this.player, "gui.shop.menu.food.name")).withStyle(ChatFormatting.GREEN, ChatFormatting.BOLD))
            .addLoreLine(Component.literal(KyoLang.tr(this.player, "gui.shop.menu.food.lore")).withStyle(ChatFormatting.GRAY))
            .setCallback((idx, t, act, gui) -> openCategoryTab("food")));

    this.setSlot(12, GuiElementBuilder.from(new ItemStack(Items.RAW_GOLD))
            .setName(Component.literal(KyoLang.tr(this.player, "gui.shop.menu.materials.name")).withStyle(ChatFormatting.YELLOW, ChatFormatting.BOLD))
            .addLoreLine(Component.literal(KyoLang.tr(this.player, "gui.shop.menu.materials.lore")).withStyle(ChatFormatting.GRAY))
            .setCallback((idx, t, act, gui) -> openCategoryTab("materials")));

    this.setSlot(14, GuiElementBuilder.from(new ItemStack(Items.DIAMOND_CHESTPLATE))
            .setName(Component.literal(KyoLang.tr(this.player, "gui.shop.menu.equipment.name")).withStyle(ChatFormatting.BLUE, ChatFormatting.BOLD))
            .addLoreLine(Component.literal(KyoLang.tr(this.player, "gui.shop.menu.equipment.lore")).withStyle(ChatFormatting.GRAY))
            .setCallback((idx, t, act, gui) -> openCategoryTab("equipment")));

    this.setSlot(15, GuiElementBuilder.from(new ItemStack(Items.ROTTEN_FLESH))
            .setName(Component.literal(KyoLang.tr(this.player, "gui.shop.menu.mob_drops.name")).withStyle(ChatFormatting.DARK_RED, ChatFormatting.BOLD))
            .addLoreLine(Component.literal(KyoLang.tr(this.player, "gui.shop.menu.mob_drops.lore")).withStyle(ChatFormatting.GRAY))
            .setCallback((idx, t, act, gui) -> openCategoryTab("mob_drops")));

    this.setSlot(16, GuiElementBuilder.from(new ItemStack(Items.HEART_OF_THE_SEA))
            .setName(Component.literal(KyoLang.tr(this.player, "gui.shop.menu.special.name")).withStyle(ChatFormatting.LIGHT_PURPLE, ChatFormatting.BOLD))
            .addLoreLine(Component.literal(KyoLang.tr(this.player, "gui.shop.menu.special.lore")).withStyle(ChatFormatting.GRAY))
            .setCallback((idx, t, act, gui) -> openCategoryTab("special")));
  }

  private void openCategoryTab(String catId) {
    this.close();
    KyoShopGui categoryMenu = new KyoShopGui(this.player, catId);
    categoryMenu.open();
    this.player.level().playSound(null, this.player.blockPosition(), SoundEvents.CHEST_OPEN, SoundSource.PLAYERS, 0.5f, 1.0f);
  }

  private void renderPage() {
    this.setTitle(Component.literal(KyoLang.tr(this.player, "gui.shop.page.title_prefix")).withStyle(ChatFormatting.GOLD)
            .append(Component.literal(getCategoryFriendlyName(currentCategory)).withStyle(ChatFormatting.YELLOW, ChatFormatting.BOLD)));

    for (int i = 0; i < this.getSize(); i++) {
      this.clearSlot(i);
    }

    List<ShopItem> filteredItems = ShopConfigManager.SHOP_ITEMS.stream()
            .filter(item -> item.category.equals(currentCategory))
            .collect(Collectors.toList());

    int maxPages = Math.max(1, (int) Math.ceil((double) filteredItems.size() / ITEMS_PER_PAGE));
    if (currentPage >= maxPages) currentPage = maxPages - 1;
    if (currentPage < 0) currentPage = 0;

    int startIndex = currentPage * ITEMS_PER_PAGE;
    int endIndex = Math.min(startIndex + ITEMS_PER_PAGE, filteredItems.size());

    for (int i = startIndex; i < endIndex; i++) {
      ShopItem shopItem = filteredItems.get(i);

      final long expectedBuyPriceInHao = shopItem.getCurrentPrice();
      final long fixedSellPriceInHao = getFixedSellPrice(shopItem);
      final Item targetItem = shopItem.item;
      ItemStack displayStack = new ItemStack(targetItem);
      int maxStackAmount = Math.max(1, displayStack.getMaxStackSize());

      GuiElementBuilder elementBuilder = GuiElementBuilder.from(displayStack.copy())
              .setName(displayStack.getHoverName().copy().withStyle(ChatFormatting.AQUA, ChatFormatting.BOLD))
              .addLoreLine(Component.literal(""))
              .addLoreLine(Component.literal(KyoLang.tr(this.player, "gui.shop.item.buy_price")).withStyle(ChatFormatting.GREEN).append(formatMoney(expectedBuyPriceInHao)))
              .addLoreLine(Component.literal(KyoLang.tr(this.player, "gui.shop.item.sell_price")).withStyle(ChatFormatting.RED).append(formatMoney(fixedSellPriceInHao)))
              .addLoreLine(Component.literal(""))
              .addLoreLine(Component.literal(KyoLang.tr(this.player, "gui.shop.item.shop_interact_header")).withStyle(ChatFormatting.GRAY))
              .addLoreLine(Component.literal(KyoLang.tr(this.player, "gui.shop.item.shop_interact_hint")).withStyle(ChatFormatting.DARK_GRAY))
              .addLoreLine(Component.literal(KyoLang.tr(this.player, "gui.shop.item.inv_interact_header")).withStyle(ChatFormatting.LIGHT_PURPLE))
              .addLoreLine(Component.literal(KyoLang.tr(this.player, "gui.shop.item.inv_interact_hint")).withStyle(ChatFormatting.YELLOW))
              .addLoreLine(Component.literal(""))
              .setCallback((indexSlot, type, actionSlot, gui) -> {
                if (type.isLeft) {
                  int buyAmount = type.shift ? maxStackAmount : 1;
                  handleBuy(this.player, targetItem, expectedBuyPriceInHao, buyAmount);
                } else if (type.isRight) {
                  if (type.shift) {
                    handleSellAll(this.player, targetItem);
                  } else {
                    handleSell(this.player, targetItem, 1);
                  }
                }
              });

      this.setSlot(i - startIndex, elementBuilder);
    }

    if (currentPage > 0) {
      GuiElementBuilder prevButton = GuiElementBuilder.from(new ItemStack(Items.ARROW))
              .setName(Component.literal(KyoLang.tr(this.player, "gui.common.prev_page")).withStyle(ChatFormatting.YELLOW))
              .setCallback((index, type, action, gui) -> {
                currentPage--;
                this.player.level().playSound(null, this.player.blockPosition(), SoundEvents.UI_BUTTON_CLICK.value(), SoundSource.PLAYERS, 0.5f, 1.0f);
                renderPage();
              });
      this.setSlot(45, prevButton);
    }

    if (currentPage < maxPages - 1) {
      GuiElementBuilder nextButton = GuiElementBuilder.from(new ItemStack(Items.ARROW))
              .setName(Component.literal(KyoLang.tr(this.player, "gui.common.next_page")).withStyle(ChatFormatting.YELLOW))
              .setCallback((index, type, action, gui) -> {
                currentPage++;
                this.player.level().playSound(null, this.player.blockPosition(), SoundEvents.UI_BUTTON_CLICK.value(), SoundSource.PLAYERS, 0.5f, 1.0f);
                renderPage();
              });
      this.setSlot(53, nextButton);
    }

    GuiElementBuilder backButton = GuiElementBuilder.from(new ItemStack(Items.OAK_DOOR))
            .setName(Component.literal(KyoLang.tr(this.player, "gui.shop.btn.back.name")).withStyle(ChatFormatting.RED, ChatFormatting.BOLD))
            .addLoreLine(Component.literal(KyoLang.tr(this.player, "gui.shop.btn.back.lore")).withStyle(ChatFormatting.GRAY))
            .setCallback((index, type, action, gui) -> {
              this.close();
              KyoShopGui mainMenu = new KyoShopGui(this.player);
              mainMenu.open();
              this.player.level().playSound(null, this.player.blockPosition(), SoundEvents.CHEST_CLOSE, SoundSource.PLAYERS, 0.5f, 0.8f);
            });
    this.setSlot(46, backButton);

    GuiElementBuilder infoButton = GuiElementBuilder.from(new ItemStack(Items.PAPER))
            .setName(Component.literal(KyoLang.tr(
                    this.player, "gui.common.page_info",
                    "{page}", String.valueOf(currentPage + 1),
                    "{total}", String.valueOf(maxPages)
            )).withStyle(ChatFormatting.WHITE));
    this.setSlot(49, infoButton);
  }

  private String getCategoryFriendlyName(String catId) {
    return switch (catId) {
      case "blocks" -> KyoLang.tr(this.player, "gui.shop.cat.blocks");
      case "food" -> KyoLang.tr(this.player, "gui.shop.cat.food");
      case "materials" -> KyoLang.tr(this.player, "gui.shop.cat.materials");
      case "equipment" -> KyoLang.tr(this.player, "gui.shop.cat.equipment");
      case "mob_drops" -> KyoLang.tr(this.player, "gui.shop.cat.mob_drops");
      default -> KyoLang.tr(this.player, "gui.shop.cat.special");
    };
  }

  @Override
  public boolean onAnyClick(int index, eu.pb4.sgui.api.ClickType type, ContainerInput action) {
    if (index < 0) return super.onAnyClick(index, type, action);

    if (currentCategory.isEmpty() && index >= this.getSize()) {
      return true;
    }

    // CƠ CHẾ 1: KÉO & THẢ BÁN (CHỈ TRONG KHUNG 0..44 CỦA TAB CHI TIẾT)
    ItemStack carried = this.player.containerMenu.getCarried();
    if (!currentCategory.isEmpty() && index < ITEMS_PER_PAGE && !carried.isEmpty()) {
      ShopItem targetShopItem = getShopItem(carried.getItem());
      if (targetShopItem != null) {
        if (isCustomOrProtectedItem(carried)) {
          this.player.sendSystemMessage(Component.literal(KyoLang.tr(this.player, "gui.shop.msg.custom_item_blocked")).withStyle(ChatFormatting.RED));
          this.player.level().playSound(null, this.player.blockPosition(), SoundEvents.VILLAGER_NO, SoundSource.PLAYERS, 1.0f, 1.0f);
          return true;
        }

        long fixedBaseSellPrice = getFixedSellPrice(targetShopItem);
        int count = carried.getCount();
        long enchantBonus = calculateEnchantmentBonus(carried);
        long totalRevenue = safeMultiplyAdd(fixedBaseSellPrice, enchantBonus, count);
        KyoEconomyState state = KyoEconomyState.getServerState(this.player.level().getServer());
        long before = state.getBalance(this.player.getUUID());
        if (totalRevenue < 0L || Long.MAX_VALUE - before < totalRevenue) {
          this.player.sendSystemMessage(Component.literal(KyoLang.tr(this.player, "gui.shop.msg.balance_full")).withStyle(ChatFormatting.RED));
          this.player.level().playSound(null, this.player.blockPosition(), SoundEvents.VILLAGER_NO, SoundSource.PLAYERS, 1.0f, 1.0f);
          return true;
        }

        Component itemHoverName = carried.getHoverName().copy();
        String itemDesc = describeItem(carried);
        this.player.containerMenu.setCarried(ItemStack.EMPTY);

        state.addBalance(this.player.getUUID(), totalRevenue);
        long after = state.getBalance(this.player.getUUID());
        ShopConfigManager.recordTradeSell(targetShopItem.item, count);
        KyoEconomyAuditLog.logMoney(
                "SHOP_DRAG_SELL",
                this.player.getUUID(), this.player.getScoreboardName(),
                totalRevenue, before, after,
                "item=" + itemDesc + " baseHao=" + fixedBaseSellPrice + " enchantHao=" + enchantBonus
        );

        this.player.sendSystemMessage(KyoLang.formatComponents(
                this.player, "gui.shop.msg.drag_sold",
                Map.of(
                        "{item}", itemHoverName,
                        "{money}", formatMoney(totalRevenue)
                ),
                "{count}", String.valueOf(count)
        ).withStyle(ChatFormatting.GREEN));
        this.player.level().playSound(null, this.player.blockPosition(), SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.PLAYERS, 1.0f, 1.0f);
        renderPage();
        return true;
      }
    }

    // CƠ CHẾ 2: TƯƠNG TÁC TẠI TÚI ĐỒ NGƯỜI CHƠI
    if (index >= this.getSize()) {
      try {
        ItemStack itemInSlot = this.player.containerMenu.getSlot(index).getItem();
        if (!itemInSlot.isEmpty()) {
          ShopItem targetShopItem = getShopItem(itemInSlot.getItem());

          if (targetShopItem == null) {
            if (type.isRight) {
              this.player.sendSystemMessage(Component.literal(KyoLang.tr(this.player, "gui.shop.msg.not_accepted")).withStyle(ChatFormatting.RED));
              this.player.level().playSound(null, this.player.blockPosition(), SoundEvents.VILLAGER_NO, SoundSource.PLAYERS, 1.0f, 1.0f);
              return true;
            }
            return super.onAnyClick(index, type, action);
          }

          if (type.isRight) {
            if (type.shift) {
              if (isCustomOrProtectedItem(itemInSlot)) {
                this.player.sendSystemMessage(Component.literal(KyoLang.tr(this.player, "gui.shop.msg.custom_item_blocked")).withStyle(ChatFormatting.RED));
                this.player.level().playSound(null, this.player.blockPosition(), SoundEvents.VILLAGER_NO, SoundSource.PLAYERS, 1.0f, 1.0f);
              } else {
                handleInventorySellItem(itemInSlot, targetShopItem);
              }
            } else {
              handleInventoryPriceCheck(itemInSlot, targetShopItem);
            }
            return true;
          }
        }
      } catch (Exception ignored) {
      }
    }

    return super.onAnyClick(index, type, action);
  }

  private void handleInventorySellItem(ItemStack stack, ShopItem targetShopItem) {
    if (isCustomOrProtectedItem(stack)) {
      this.player.sendSystemMessage(Component.literal(KyoLang.tr(this.player, "gui.shop.msg.custom_item_blocked")).withStyle(ChatFormatting.RED));
      this.player.level().playSound(null, this.player.blockPosition(), SoundEvents.VILLAGER_NO, SoundSource.PLAYERS, 1.0f, 1.0f);
      return;
    }

    long fixedBaseSellPrice = getFixedSellPrice(targetShopItem);
    int count = stack.getCount();
    long enchantBonus = calculateEnchantmentBonus(stack);
    long totalRevenue = safeMultiplyAdd(fixedBaseSellPrice, enchantBonus, count);
    KyoEconomyState state = KyoEconomyState.getServerState(this.player.level().getServer());
    long before = state.getBalance(this.player.getUUID());
    if (totalRevenue < 0L || Long.MAX_VALUE - before < totalRevenue) {
      this.player.sendSystemMessage(Component.literal(KyoLang.tr(this.player, "gui.shop.msg.balance_full")).withStyle(ChatFormatting.RED));
      this.player.level().playSound(null, this.player.blockPosition(), SoundEvents.VILLAGER_NO, SoundSource.PLAYERS, 1.0f, 1.0f);
      return;
    }

    Component itemHoverName = stack.getHoverName().copy();
    String itemDesc = describeItem(stack);
    stack.setCount(0);
    this.player.getInventory().setChanged();

    state.addBalance(this.player.getUUID(), totalRevenue);
    long after = state.getBalance(this.player.getUUID());
    ShopConfigManager.recordTradeSell(targetShopItem.item, count);
    KyoEconomyAuditLog.logMoney(
            "SHOP_INV_SELL",
            this.player.getUUID(), this.player.getScoreboardName(),
            totalRevenue, before, after,
            "item=" + itemDesc + " baseHao=" + fixedBaseSellPrice + " enchantHao=" + enchantBonus
    );

    this.player.sendSystemMessage(KyoLang.formatComponents(
            this.player, "gui.shop.msg.inv_sold",
            Map.of(
                    "{item}", itemHoverName,
                    "{money}", formatMoney(totalRevenue)
            ),
            "{count}", String.valueOf(count)
    ).withStyle(ChatFormatting.GREEN));
    this.player.level().playSound(null, this.player.blockPosition(), SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.PLAYERS, 1.0f, 1.0f);
    if (!currentCategory.isEmpty()) renderPage();
  }

  private void handleInventoryPriceCheck(ItemStack stack, ShopItem targetShopItem) {
    long fixedBaseSellPrice = getFixedSellPrice(targetShopItem);
    long enchantBonus = calculateEnchantmentBonus(stack);
    long finalPriceInHao = fixedBaseSellPrice + enchantBonus;

    this.player.sendSystemMessage(Component.literal(KyoLang.tr(this.player, "gui.shop.appraise.header")).withStyle(ChatFormatting.LIGHT_PURPLE));
    this.player.sendSystemMessage(KyoLang.formatComponents(
            this.player, "gui.shop.appraise.item",
            Map.of("{item}", stack.getHoverName())
    ).withStyle(ChatFormatting.GRAY));
    this.player.sendSystemMessage(KyoLang.formatComponents(
            this.player, "gui.shop.appraise.base",
            Map.of("{money}", formatMoney(fixedBaseSellPrice))
    ).withStyle(ChatFormatting.GRAY));

    if (stack.isDamageableItem() && stack.getMaxDamage() > 0) {
      double ratio = getRemainingDurabilityRatio(stack);
      int percent = (int) Math.round(ratio * 100.0);
      if (ratio < MIN_DURABILITY_FOR_BONUS) {
        this.player.sendSystemMessage(Component.literal(KyoLang.tr(
                this.player, "gui.shop.appraise.durability_low",
                "{percent}", String.valueOf(percent)
        )).withStyle(ChatFormatting.RED));
      } else {
        this.player.sendSystemMessage(Component.literal(KyoLang.tr(
                this.player, "gui.shop.appraise.durability",
                "{percent}", String.valueOf(percent)
        )).withStyle(percent >= 100 ? ChatFormatting.GREEN : ChatFormatting.YELLOW));
      }
    }

    this.player.sendSystemMessage(KyoLang.formatComponents(
            this.player, "gui.shop.appraise.enchant",
            Map.of("{money}", formatMoney(enchantBonus))
    ).withStyle(ChatFormatting.GRAY));
    this.player.sendSystemMessage(KyoLang.formatComponents(
            this.player, "gui.shop.appraise.total",
            Map.of("{money}", formatMoney(finalPriceInHao))
    ).withStyle(ChatFormatting.GREEN, ChatFormatting.BOLD));
    if (isCustomOrProtectedItem(stack)) {
      this.player.sendSystemMessage(Component.literal(KyoLang.tr(this.player, "gui.shop.appraise.custom_warning"))
              .withStyle(ChatFormatting.RED));
    }
    this.player.sendSystemMessage(Component.literal(KyoLang.tr(this.player, "gui.shop.appraise.footer")).withStyle(ChatFormatting.LIGHT_PURPLE));
    this.player.level().playSound(null, this.player.blockPosition(), SoundEvents.EXPERIENCE_ORB_PICKUP, SoundSource.PLAYERS, 1.0f, 1.2f);
  }

  private MutableComponent formatMoney(long totalHao) {
    return KyoLang.formatMoneyComponent(this.player, totalHao);
  }

  private double getRemainingDurabilityRatio(ItemStack stack) {
    if (!stack.isDamageableItem() || stack.getMaxDamage() <= 0) {
      return 1.0;
    }
    int maxDamage = stack.getMaxDamage();
    int remaining = Math.max(0, maxDamage - stack.getDamageValue());
    return Math.max(0.0, Math.min(1.0, (double) remaining / maxDamage));
  }

  private String extractEnchantmentPath(Holder<Enchantment> enchantHolder) {
    if (enchantHolder == null) {
      return "";
    }
    return enchantHolder.unwrapKey()
            .map(key -> key.identifier().getPath().toLowerCase(Locale.ROOT))
            .orElseGet(() -> {
              String raw = enchantHolder.toString().toLowerCase(Locale.ROOT);
              int slashIdx = raw.indexOf(" / ");
              if (slashIdx >= 0) {
                int endBracket = raw.indexOf(']', slashIdx + 3);
                if (endBracket > slashIdx + 3) {
                  String fullId = raw.substring(slashIdx + 3, endBracket).trim();
                  int colonIdx = fullId.indexOf(':');
                  return colonIdx >= 0 ? fullId.substring(colonIdx + 1) : fullId;
                }
              }
              return raw;
            });
  }

  private long calculateEnchantmentBonus(ItemStack stack) {
    double durabilityRatio = getRemainingDurabilityRatio(stack);
    if (durabilityRatio < MIN_DURABILITY_FOR_BONUS) {
      return 0L;
    }

    ItemEnchantments enchantments = stack.getOrDefault(DataComponents.ENCHANTMENTS, ItemEnchantments.EMPTY);
    if (enchantments.isEmpty()) {
      enchantments = stack.getOrDefault(DataComponents.STORED_ENCHANTMENTS, ItemEnchantments.EMPTY);
    }
    if (enchantments.isEmpty()) {
      return 0L;
    }

    long rawBonus = 0L;
    for (var entry : enchantments.entrySet()) {
      String enchantPath = extractEnchantmentPath(entry.getKey());
      int level = entry.getIntValue();

      rawBonus += switch (enchantPath) {
        case "binding_curse", "vanishing_curse", "curse_of_binding", "curse_of_vanishing" -> 0L;
        case "mending" -> 200_000L;
        case "fortune", "looting", "silk_touch", "infinity", "wind_burst", "swift_sneak" -> level * 50_000L;
        case "sharpness", "efficiency", "protection", "unbreaking", "power", "breach", "density",
             "sweeping_edge", "lunge", "channeling", "multishot", "piercing", "quick_charge",
             "riptide", "loyalty" -> level * 25_000L;
        case "fire_protection", "blast_protection", "projectile_protection",
             "smite", "bane_of_arthropods", "knockback", "punch", "fire_aspect", "flame",
             "thorns", "feather_falling", "depth_strider", "frost_walker", "soul_speed",
             "respiration", "aqua_affinity", "luck_of_the_sea", "lure", "impaling" -> level * 10_000L;
        default -> level * 5_000L;
      };
    }

    if (rawBonus <= 0L) {
      return 0L;
    }
    return Math.round(rawBonus * durabilityRatio);
  }

  private ShopItem getShopItem(Item item) {
    for (ShopItem shopItem : ShopConfigManager.SHOP_ITEMS) {
      if (shopItem.item == item) return shopItem;
    }
    return null;
  }

  private long getFixedSellPrice(ShopItem item) {
    long referencePrice = item.minPrice > 0L ? item.minPrice : item.price;
    return (long) Math.max(1L, referencePrice * SELL_RATIO);
  }

  private void handleSell(ServerPlayer seller, Item itemType, int amount) {
    ShopItem currentShopItem = getShopItem(itemType);
    if (currentShopItem == null) {
      seller.sendSystemMessage(Component.literal(KyoLang.tr(seller, "gui.shop.msg.item_unavailable")).withStyle(ChatFormatting.RED));
      seller.level().playSound(null, seller.blockPosition(), SoundEvents.VILLAGER_NO, SoundSource.PLAYERS, 1.0f, 1.0f);
      renderPage();
      return;
    }

    long basePriceInHao = getFixedSellPrice(currentShopItem);
    int slotWithItem = -1;
    boolean skippedCustom = false;
    long enchantBonus = 0L;
    Component itemHoverName = new ItemStack(itemType).getHoverName();

    for (int i = 0; i < seller.getInventory().getContainerSize(); i++) {
      ItemStack stack = seller.getInventory().getItem(i);
      if (stack.getItem() == itemType) {
        if (isCustomOrProtectedItem(stack)) {
          skippedCustom = true;
          continue;
        }
        if (stack.getCount() >= amount) {
          slotWithItem = i;
          enchantBonus = calculateEnchantmentBonus(stack);
          itemHoverName = stack.getHoverName().copy();
          break;
        }
      }
    }

    if (slotWithItem == -1) {
      String errKey = skippedCustom ? "gui.shop.msg.custom_item_blocked" : "gui.shop.msg.sell_not_found";
      seller.sendSystemMessage(Component.literal(KyoLang.tr(seller, errKey)).withStyle(ChatFormatting.RED));
      seller.level().playSound(null, seller.blockPosition(), SoundEvents.VILLAGER_NO, SoundSource.PLAYERS, 1.0f, 1.0f);
      return;
    }

    long finalPrice = safeMultiplyAdd(basePriceInHao, enchantBonus, amount);
    KyoEconomyState state = KyoEconomyState.getServerState(seller.level().getServer());
    long before = state.getBalance(seller.getUUID());
    if (finalPrice < 0L || Long.MAX_VALUE - before < finalPrice) {
      seller.sendSystemMessage(Component.literal(KyoLang.tr(seller, "gui.shop.msg.balance_full")).withStyle(ChatFormatting.RED));
      seller.level().playSound(null, seller.blockPosition(), SoundEvents.VILLAGER_NO, SoundSource.PLAYERS, 1.0f, 1.0f);
      return;
    }

    seller.getInventory().getItem(slotWithItem).shrink(amount);
    seller.getInventory().setChanged();
    state.addBalance(seller.getUUID(), finalPrice);
    long after = state.getBalance(seller.getUUID());
    ShopConfigManager.recordTradeSell(itemType, amount);
    KyoEconomyAuditLog.logMoney(
            "SHOP_SELL",
            seller.getUUID(), seller.getScoreboardName(),
            finalPrice, before, after,
            "item=" + BuiltInRegistries.ITEM.getKey(itemType) + " x" + amount
                    + " baseHao=" + basePriceInHao + " enchantHao=" + enchantBonus
    );

    seller.sendSystemMessage(KyoLang.formatComponents(
            seller, "gui.shop.msg.sell_one_success",
            Map.of(
                    "{item}", itemHoverName,
                    "{money}", KyoLang.formatMoneyComponent(seller, finalPrice)
            )
    ).withStyle(ChatFormatting.GREEN));
    seller.level().playSound(null, seller.blockPosition(), SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.PLAYERS, 1.0f, 1.0f);
    renderPage();
  }

  private void handleSellAll(ServerPlayer seller, Item itemType) {
    ShopItem currentShopItem = getShopItem(itemType);
    if (currentShopItem == null) {
      seller.sendSystemMessage(Component.literal(KyoLang.tr(seller, "gui.shop.msg.item_unavailable")).withStyle(ChatFormatting.RED));
      seller.level().playSound(null, seller.blockPosition(), SoundEvents.VILLAGER_NO, SoundSource.PLAYERS, 1.0f, 1.0f);
      renderPage();
      return;
    }

    long basePriceInHao = getFixedSellPrice(currentShopItem);
    int totalAmount = 0;
    int skippedCustomStacks = 0;
    long totalRevenue = 0L;
    boolean overflowed = false;
    Component itemHoverName = new ItemStack(itemType).getHoverName();

    // Lượt 1: tính toán tổng số lượng và kiểm tra tràn số trước khi xóa đồ
    for (int i = 0; i < seller.getInventory().getContainerSize(); i++) {
      ItemStack stack = seller.getInventory().getItem(i);
      if (stack.getItem() == itemType) {
        if (isCustomOrProtectedItem(stack)) {
          skippedCustomStacks++;
          continue;
        }
        int count = stack.getCount();
        long itemEnchantBonus = calculateEnchantmentBonus(stack);
        long stackRevenue = safeMultiplyAdd(basePriceInHao, itemEnchantBonus, count);
        if (stackRevenue < 0L || Long.MAX_VALUE - totalRevenue < stackRevenue) {
          overflowed = true;
          break;
        }
        totalRevenue += stackRevenue;
        totalAmount += count;
      }
    }

    if (overflowed) {
      seller.sendSystemMessage(Component.literal(KyoLang.tr(seller, "gui.shop.msg.balance_full")).withStyle(ChatFormatting.RED));
      seller.level().playSound(null, seller.blockPosition(), SoundEvents.VILLAGER_NO, SoundSource.PLAYERS, 1.0f, 1.0f);
      return;
    }

    if (totalAmount <= 0) {
      String errKey = skippedCustomStacks > 0 ? "gui.shop.msg.custom_item_blocked" : "gui.shop.msg.sell_all_not_found";
      seller.sendSystemMessage(Component.literal(KyoLang.tr(seller, errKey)).withStyle(ChatFormatting.RED));
      seller.level().playSound(null, seller.blockPosition(), SoundEvents.VILLAGER_NO, SoundSource.PLAYERS, 1.0f, 1.0f);
      return;
    }

    KyoEconomyState state = KyoEconomyState.getServerState(seller.level().getServer());
    long before = state.getBalance(seller.getUUID());
    if (Long.MAX_VALUE - before < totalRevenue) {
      seller.sendSystemMessage(Component.literal(KyoLang.tr(seller, "gui.shop.msg.balance_full")).withStyle(ChatFormatting.RED));
      seller.level().playSound(null, seller.blockPosition(), SoundEvents.VILLAGER_NO, SoundSource.PLAYERS, 1.0f, 1.0f);
      return;
    }

    // Lượt 2: thực sự xóa các ô hợp lệ và cộng tiền
    for (int i = 0; i < seller.getInventory().getContainerSize(); i++) {
      ItemStack stack = seller.getInventory().getItem(i);
      if (stack.getItem() == itemType && !isCustomOrProtectedItem(stack)) {
        stack.setCount(0);
      }
    }

    seller.getInventory().setChanged();
    state.addBalance(seller.getUUID(), totalRevenue);
    long after = state.getBalance(seller.getUUID());
    ShopConfigManager.recordTradeSell(itemType, totalAmount);
    KyoEconomyAuditLog.logMoney(
            "SHOP_SELL_ALL",
            seller.getUUID(), seller.getScoreboardName(),
            totalRevenue, before, after,
            "item=" + BuiltInRegistries.ITEM.getKey(itemType) + " x" + totalAmount
                    + " baseHao=" + basePriceInHao
    );

    seller.sendSystemMessage(KyoLang.formatComponents(
            seller, "gui.shop.msg.sell_all_success",
            Map.of(
                    "{item}", itemHoverName,
                    "{money}", KyoLang.formatMoneyComponent(seller, totalRevenue)
            ),
            "{count}", String.valueOf(totalAmount)
    ).withStyle(ChatFormatting.GREEN));
    if (skippedCustomStacks > 0) {
      seller.sendSystemMessage(Component.literal(KyoLang.tr(
              seller, "gui.shop.msg.custom_item_skipped",
              "{count}", String.valueOf(skippedCustomStacks)
      )).withStyle(ChatFormatting.YELLOW));
    }
    seller.level().playSound(null, seller.blockPosition(), SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.PLAYERS, 1.0f, 1.0f);
    renderPage();
  }

  private void handleBuy(ServerPlayer buyer, Item itemType, long expectedUnitPriceInHao, int amount) {
    if (amount <= 0 || expectedUnitPriceInHao <= 0L) return;

    ShopItem currentShopItem = getShopItem(itemType);
    if (currentShopItem == null) {
      buyer.sendSystemMessage(Component.literal(KyoLang.tr(buyer, "gui.shop.msg.item_unavailable")).withStyle(ChatFormatting.RED));
      buyer.level().playSound(null, buyer.blockPosition(), SoundEvents.VILLAGER_NO, SoundSource.PLAYERS, 1.0f, 1.0f);
      renderPage();
      return;
    }

    long actualUnitPriceInHao = currentShopItem.getCurrentPrice();
    if (actualUnitPriceInHao <= 0L) return;
    if (actualUnitPriceInHao != expectedUnitPriceInHao) {
      buyer.sendSystemMessage(KyoLang.formatComponents(
              buyer, "gui.shop.msg.price_changed",
              Map.of(
                      "{old}", KyoLang.formatMoneyComponent(buyer, expectedUnitPriceInHao),
                      "{new}", KyoLang.formatMoneyComponent(buyer, actualUnitPriceInHao)
              )
      ).withStyle(ChatFormatting.RED));
      buyer.level().playSound(null, buyer.blockPosition(), SoundEvents.VILLAGER_NO, SoundSource.PLAYERS, 1.0f, 1.0f);
      renderPage();
      return;
    }

    long totalPriceInHao;
    try {
      totalPriceInHao = Math.multiplyExact(actualUnitPriceInHao, amount);
    } catch (ArithmeticException e) {
      buyer.sendSystemMessage(Component.literal(KyoLang.tr(buyer, "cmd.error.nan_or_inf")).withStyle(ChatFormatting.RED));
      buyer.level().playSound(null, buyer.blockPosition(), SoundEvents.VILLAGER_NO, SoundSource.PLAYERS, 1.0f, 1.0f);
      return;
    }

    ItemStack purchasedItem = new ItemStack(itemType, amount);
    if (!KyoMarketState.canFitEntireStack(buyer, purchasedItem)) {
      buyer.sendSystemMessage(Component.literal(KyoLang.tr(buyer, "gui.shop.msg.buy_inventory_full")).withStyle(ChatFormatting.RED));
      buyer.level().playSound(null, buyer.blockPosition(), SoundEvents.VILLAGER_NO, SoundSource.PLAYERS, 1.0f, 1.0f);
      return;
    }

    KyoEconomyState state = KyoEconomyState.getServerState(buyer.level().getServer());
    long before = state.getBalance(buyer.getUUID());
    if (before < totalPriceInHao || !state.removeBalance(buyer.getUUID(), totalPriceInHao)) {
      buyer.sendSystemMessage(KyoLang.formatComponents(
              buyer, "gui.shop.msg.buy_not_enough",
              Map.of("{money}", KyoLang.formatMoneyComponent(buyer, totalPriceInHao))
      ).withStyle(ChatFormatting.RED));
      buyer.level().playSound(null, buyer.blockPosition(), SoundEvents.VILLAGER_NO, SoundSource.PLAYERS, 1.0f, 1.0f);
      return;
    }

    Component itemHoverName = purchasedItem.getHoverName().copy();
    buyer.getInventory().add(purchasedItem);
    long after = state.getBalance(buyer.getUUID());
    ShopConfigManager.recordTradeBuy(itemType, amount);
    KyoEconomyAuditLog.logMoney(
            "SHOP_BUY",
            buyer.getUUID(), buyer.getScoreboardName(),
            -totalPriceInHao, before, after,
            "item=" + BuiltInRegistries.ITEM.getKey(itemType) + " x" + amount + " unitHao=" + actualUnitPriceInHao
    );

    buyer.sendSystemMessage(KyoLang.formatComponents(
            buyer, "gui.shop.msg.buy_success",
            Map.of(
                    "{item}", itemHoverName,
                    "{money}", KyoLang.formatMoneyComponent(buyer, totalPriceInHao)
            ),
            "{count}", String.valueOf(amount)
    ).withStyle(ChatFormatting.GREEN));
    buyer.level().playSound(null, buyer.blockPosition(), SoundEvents.PLAYER_LEVELUP, SoundSource.PLAYERS, 0.5f, 1.0f);
    renderPage();
  }
}