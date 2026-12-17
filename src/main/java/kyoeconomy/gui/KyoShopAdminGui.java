package kyoeconomy.gui;

import eu.pb4.sgui.api.ClickType;
import eu.pb4.sgui.api.elements.GuiElementBuilder;
import eu.pb4.sgui.api.gui.SimpleGui;
import kyoeconomy.audit.KyoEconomyAuditLog;
import kyoeconomy.config.KyoEconomyConfig;
import kyoeconomy.config.ShopConfigManager;
import kyoeconomy.data.KyoLeaderboardManager;
import kyoeconomy.data.ShopItem;
import kyoeconomy.lang.KyoLang;
import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.Rarity;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

public class KyoShopAdminGui extends SimpleGui {

  private enum AdminMode {
    EDIT_PRICE("admin.shop.mode.edit_price", ChatFormatting.GREEN, Items.EMERALD),
    EDIT_DYNAMIC("admin.shop.mode.edit_dynamic", ChatFormatting.AQUA, Items.CLOCK),
    EDIT_CATEGORY("admin.shop.mode.edit_category", ChatFormatting.LIGHT_PURPLE, Items.NAME_TAG),
    DELETE("admin.shop.mode.delete", ChatFormatting.RED, Items.TNT);

    final String langKey;
    final ChatFormatting color;
    final Item icon;

    AdminMode(String langKey, ChatFormatting color, Item icon) {
      this.langKey = langKey;
      this.color = color;
      this.icon = icon;
    }

    AdminMode next() {
      AdminMode[] vals = values();
      return vals[(this.ordinal() + 1) % vals.length];
    }
  }

  private record PriceRange(long minHao, long maxHao) {
    long midHao() {
      long safeMin = Math.max(1L, minHao);
      long safeMax = Math.max(safeMin, maxHao);
      return Math.max(1L, safeMin + (safeMax - safeMin) / 2L);
    }
  }

  private static final List<String> CATEGORIES = List.of(
          "blocks", "food", "materials", "equipment", "mob_drops", "special"
  );

  private static final long[] PRICE_STEPS_HAO = {
          10L,          // 0.01 Xu
          100L,         // 0.1 Xu
          1_000L,       // 1 Xu
          10_000L,      // 10 Xu
          100_000L,     // 100 Xu
          1_000_000L,   // 1,000 Xu
          10_000_000L   // 10,000 Xu
  };

  private static final long MAX_SHOP_PRICE_HAO = 1_000_000_000_000_000L; // 1,000 tỷ Xu

  private static final Set<KyoShopAdminGui> OPEN_GUIS = ConcurrentHashMap.newKeySet();

  private int currentPage = 0;
  private static final int ITEMS_PER_PAGE = 45;

  private AdminMode mode = AdminMode.EDIT_PRICE;
  private String categoryFilter = "all";
  private int stepIndex = 1; // Mặc định: 100 Hào (0.1 Xu)

  public KyoShopAdminGui(ServerPlayer player) {
    super(MenuType.GENERIC_9x6, player, false);
    OPEN_GUIS.removeIf(gui -> !gui.isOpen());
    OPEN_GUIS.add(this);
    renderPage();
  }

  private static void refreshAllOpenGuis() {
    OPEN_GUIS.removeIf(gui -> !gui.isOpen());
    for (KyoShopAdminGui gui : OPEN_GUIS) {
      gui.renderPage();
    }
  }

  private static long safeAdjustShopPrice(long current, long magnitude, boolean increase) {
    if (increase) {
      long base = Math.max(0L, current);
      return (base > MAX_SHOP_PRICE_HAO - magnitude) ? MAX_SHOP_PRICE_HAO : Math.max(1L, base + magnitude);
    }
    return (current - 1L <= magnitude) ? 1L : current - magnitude;
  }

  private static String extractPathSafe(String itemId) {
    if (itemId == null || itemId.isBlank()) return "";
    Identifier parsed = Identifier.tryParse(itemId);
    if (parsed != null) {
      return parsed.getPath().toLowerCase(Locale.ROOT);
    }
    int colon = itemId.indexOf(':');
    return (colon >= 0 ? itemId.substring(colon + 1) : itemId).toLowerCase(Locale.ROOT);
  }

  private long getCurrentStepHao() {
    return PRICE_STEPS_HAO[stepIndex];
  }

  private String getCategoryLabel(String catId) {
    if ("all".equals(catId)) {
      return KyoLang.tr(this.player, "admin.shop.filter.all");
    }
    return switch (catId) {
      case "blocks" -> KyoLang.tr(this.player, "gui.shop.cat.blocks");
      case "food" -> KyoLang.tr(this.player, "gui.shop.cat.food");
      case "materials" -> KyoLang.tr(this.player, "gui.shop.cat.materials");
      case "equipment" -> KyoLang.tr(this.player, "gui.shop.cat.equipment");
      case "mob_drops" -> KyoLang.tr(this.player, "gui.shop.cat.mob_drops");
      default -> KyoLang.tr(this.player, "gui.shop.cat.special");
    };
  }

  private String detectDefaultCategory(ItemStack stack) {
    Item item = stack.getItem();

    if (item == Items.ROTTEN_FLESH || item == Items.BONE || item == Items.GUNPOWDER
            || item == Items.STRING || item == Items.SPIDER_EYE || item == Items.ENDER_PEARL
            || item == Items.BLAZE_ROD || item == Items.SLIME_BALL || item == Items.GHAST_TEAR
            || item == Items.PHANTOM_MEMBRANE || item == Items.BREEZE_ROD || item == Items.INK_SAC
            || item == Items.GLOW_INK_SAC || item == Items.FEATHER || item == Items.LEATHER
            || item == Items.MAGMA_CREAM || item == Items.SHULKER_SHELL || item == Items.PRISMARINE_SHARD
            || item == Items.PRISMARINE_CRYSTALS || item == Items.RABBIT_FOOT || item == Items.RABBIT_HIDE) {
      return "mob_drops";
    }

    if (stack.is(ItemTags.SWORDS) || stack.is(ItemTags.AXES) || stack.is(ItemTags.PICKAXES)
            || stack.is(ItemTags.SHOVELS) || stack.is(ItemTags.HOES) || stack.is(ItemTags.HEAD_ARMOR)
            || stack.is(ItemTags.CHEST_ARMOR) || stack.is(ItemTags.LEG_ARMOR) || stack.is(ItemTags.FOOT_ARMOR)
            || item == Items.BOW || item == Items.CROSSBOW || item == Items.SHIELD || item == Items.FISHING_ROD
            || item == Items.ARROW || item == Items.SPECTRAL_ARROW || item == Items.TIPPED_ARROW
            || item == Items.NAME_TAG || item == Items.LEAD || item == Items.SHEARS || item == Items.FLINT_AND_STEEL) {
      return "equipment";
    }

    if (stack.has(DataComponents.FOOD) || item == Items.WHEAT || item == Items.WHEAT_SEEDS
            || item == Items.BEETROOT_SEEDS || item == Items.MELON_SEEDS || item == Items.PUMPKIN_SEEDS
            || item == Items.SUGAR_CANE || item == Items.COCOA_BEANS || item == Items.NETHER_WART
            || item == Items.EGG || item == Items.KELP || item == Items.LILY_PAD || item == Items.MILK_BUCKET) {
      return "food";
    }

    if (item == Items.RAW_IRON || item == Items.RAW_GOLD || item == Items.RAW_COPPER
            || item == Items.IRON_INGOT || item == Items.GOLD_INGOT || item == Items.COPPER_INGOT
            || item == Items.DIAMOND || item == Items.EMERALD || item == Items.NETHERITE_INGOT
            || item == Items.NETHERITE_SCRAP || item == Items.COAL || item == Items.CHARCOAL
            || item == Items.FLINT || item == Items.REDSTONE || item == Items.LAPIS_LAZULI
            || item == Items.QUARTZ || item == Items.AMETHYST_SHARD || item == Items.STICK
            || item == Items.BOWL || item == Items.GLASS_BOTTLE || item == Items.BONE_MEAL
            || item == Items.CLAY_BALL || item == Items.BRICK || item == Items.NETHER_BRICK
            || item == Items.IRON_NUGGET || item == Items.GOLD_NUGGET || item == Items.PAPER || item == Items.BOOK) {
      return "materials";
    }

    if (item instanceof BlockItem) {
      return "blocks";
    }

    return "special";
  }

  private PriceRange suggestDynamicRangeFromShop(ItemStack stack, String targetCategory) {
    Identifier key = BuiltInRegistries.ITEM.getKey(stack.getItem());
    String path = key.getPath().toLowerCase(Locale.ROOT);

    PriceRange recipeRange = estimateFromCraftingRecipe(path);
    if (recipeRange != null) {
      return cleanRange(recipeRange.minHao(), recipeRange.maxHao());
    }

    List<ShopItem> allItems = ShopConfigManager.SHOP_ITEMS;
    if (!allItems.isEmpty()) {
      String familySuffix = extractFamilySuffix(path);
      if (!familySuffix.isEmpty()) {
        List<ShopItem> sameFamily = allItems.stream()
                .filter(si -> {
                  String otherPath = extractPathSafe(si.id);
                  return familySuffix.equals(extractFamilySuffix(otherPath));
                })
                .toList();
        if (!sameFamily.isEmpty()) {
          return aggregateRangeFromPeers(sameFamily);
        }
      }

      String materialPrefix = extractMaterialPrefix(path);
      if (!materialPrefix.isEmpty()) {
        List<ShopItem> sameMaterial = allItems.stream()
                .filter(si -> {
                  String otherPath = extractPathSafe(si.id);
                  return materialPrefix.equals(extractMaterialPrefix(otherPath));
                })
                .toList();
        if (!sameMaterial.isEmpty()) {
          return aggregateRangeFromPeers(sameMaterial);
        }
      }

      List<ShopItem> sameCategory = allItems.stream()
              .filter(si -> si.category.equalsIgnoreCase(targetCategory))
              .toList();
      if (!sameCategory.isEmpty()) {
        return aggregateRangeFromPeers(sameCategory);
      }
    }

    Rarity rarity = stack.getOrDefault(DataComponents.RARITY, Rarity.COMMON);
    long baseFallback = switch (rarity) {
      case COMMON -> (stack.getMaxStackSize() == 1) ? 500L : 100L;
      case UNCOMMON -> 1_000L;
      case RARE -> 10_000L;
      case EPIC -> 50_000L;
    };
    return cleanRange(baseFallback, Math.round(baseFallback * 2.0));
  }

  private PriceRange getItemRangeByPath(String itemPath) {
    String fullId = itemPath.contains(":") ? itemPath : "minecraft:" + itemPath;
    ShopItem direct = ShopConfigManager.getShopItemById(fullId);
    if (direct != null) {
      long min = direct.minPrice > 0L ? direct.minPrice : Math.max(1L, direct.price);
      long max = direct.maxPrice > min ? direct.maxPrice : Math.round(min * 2.0);
      return new PriceRange(min, max);
    }
    return null;
  }

  private PriceRange getFamilyMedianRange(String familySuffix) {
    List<ShopItem> peers = ShopConfigManager.SHOP_ITEMS.stream()
            .filter(si -> {
              String otherPath = extractPathSafe(si.id);
              return familySuffix.equals(extractFamilySuffix(otherPath));
            })
            .toList();
    return peers.isEmpty() ? null : aggregateRangeFromPeers(peers);
  }

  private PriceRange scaleRange(PriceRange base, double multiplier) {
    if (base == null) return null;
    return new PriceRange(
            Math.max(1L, Math.round(base.minHao() * multiplier)),
            Math.max(2L, Math.round(base.maxHao() * multiplier))
    );
  }

  private PriceRange combineRanges(PriceRange a, double multA, PriceRange b, double multB) {
    if (a == null && b == null) return null;
    if (a == null) return scaleRange(b, multB);
    if (b == null) return scaleRange(a, multA);
    return new PriceRange(
            Math.max(1L, Math.round(a.minHao() * multA + b.minHao() * multB)),
            Math.max(2L, Math.round(a.maxHao() * multA + b.maxHao() * multB))
    );
  }

  private PriceRange estimateFromCraftingRecipe(String path) {
    PriceRange logBase = getFamilyMedianRange("block_log");
    PriceRange stoneBase = getItemRangeByPath("cobblestone");
    PriceRange stickBase = getItemRangeByPath("stick");

    if (logBase != null) {
      if (path.endsWith("_wood") || path.startsWith("stripped_")) {
        return scaleRange(logBase, 1.0);
      }
      if (path.endsWith("_planks")) {
        return scaleRange(logBase, 0.25);
      }
      if (isWoodVariant(path)) {
        if (path.endsWith("_stairs")) return scaleRange(logBase, 0.375);
        if (path.endsWith("_slab")) return scaleRange(logBase, 0.125);
        if (path.endsWith("_fence")) return scaleRange(logBase, 0.38);
        if (path.endsWith("_fence_gate")) return scaleRange(logBase, 1.0);
        if (path.endsWith("_door")) return scaleRange(logBase, 0.50);
        if (path.endsWith("_trapdoor")) return scaleRange(logBase, 0.75);
        if (path.endsWith("_pressure_plate")) return scaleRange(logBase, 0.50);
        if (path.endsWith("_button")) return scaleRange(logBase, 0.25);
        if (path.endsWith("_boat") || path.endsWith("_raft")) return scaleRange(logBase, 1.25);
        if (path.endsWith("_chest_boat") || path.endsWith("_chest_raft")) return scaleRange(logBase, 3.25);
        if (path.endsWith("_sign")) return scaleRange(logBase, 0.55);
        if (path.endsWith("_hanging_sign")) return scaleRange(logBase, 1.20);
      }
    }

    if (stoneBase != null && isStoneVariant(path)) {
      if (path.endsWith("_stairs")) return scaleRange(stoneBase, 1.5);
      if (path.endsWith("_slab")) return scaleRange(stoneBase, 0.5);
      if (path.endsWith("_wall") || path.endsWith("_bricks") || path.startsWith("polished_") || path.startsWith("chiseled_")) {
        return scaleRange(stoneBase, 1.2);
      }
      if (path.equals("stone") || path.equals("smooth_stone")) {
        return scaleRange(stoneBase, 1.2);
      }
    }

    switch (path) {
      case "iron_block" -> { return scaleRange(getItemRangeByPath("iron_ingot"), 9.0); }
      case "gold_block" -> { return scaleRange(getItemRangeByPath("gold_ingot"), 9.0); }
      case "copper_block", "cut_copper" -> { return scaleRange(getItemRangeByPath("copper_ingot"), 9.0); }
      case "diamond_block" -> { return scaleRange(getItemRangeByPath("diamond"), 9.0); }
      case "emerald_block" -> { return scaleRange(getItemRangeByPath("emerald"), 9.0); }
      case "netherite_block" -> { return scaleRange(getItemRangeByPath("netherite_ingot"), 9.0); }
      case "coal_block" -> { return scaleRange(getItemRangeByPath("coal"), 9.0); }
      case "redstone_block" -> { return scaleRange(getItemRangeByPath("redstone"), 9.0); }
      case "lapis_block" -> { return scaleRange(getItemRangeByPath("lapis_lazuli"), 9.0); }
      case "quartz_block", "smooth_quartz", "quartz_bricks", "chiseled_quartz_block", "quartz_pillar" -> {
        return scaleRange(getItemRangeByPath("quartz"), 4.0);
      }
      case "bone_block" -> { return scaleRange(getItemRangeByPath("bone_meal"), 9.0); }
      case "hay_block" -> { return scaleRange(getItemRangeByPath("wheat"), 9.0); }
      case "dried_kelp_block" -> { return scaleRange(getItemRangeByPath("kelp"), 9.0); }
      case "raw_iron_block" -> { return scaleRange(getItemRangeByPath("iron_ingot"), 8.0); }
      case "raw_gold_block" -> { return scaleRange(getItemRangeByPath("gold_ingot"), 8.0); }
      case "raw_copper_block" -> { return scaleRange(getItemRangeByPath("copper_ingot"), 8.0); }
    }

    if (path.equals("raw_iron") || path.endsWith("iron_ore")) return scaleRange(getItemRangeByPath("iron_ingot"), 0.9);
    if (path.equals("raw_gold") || path.endsWith("gold_ore")) return scaleRange(getItemRangeByPath("gold_ingot"), 0.9);
    if (path.equals("raw_copper") || path.endsWith("copper_ore")) return scaleRange(getItemRangeByPath("copper_ingot"), 0.9);
    if (path.endsWith("diamond_ore")) return scaleRange(getItemRangeByPath("diamond"), 1.0);
    if (path.endsWith("emerald_ore")) return scaleRange(getItemRangeByPath("emerald"), 1.0);
    if (path.endsWith("coal_ore")) return scaleRange(getItemRangeByPath("coal"), 1.0);
    if (path.endsWith("lapis_ore")) return scaleRange(getItemRangeByPath("lapis_lazuli"), 4.0);
    if (path.endsWith("redstone_ore")) return scaleRange(getItemRangeByPath("redstone"), 4.0);
    if (path.equals("nether_quartz_ore")) return scaleRange(getItemRangeByPath("quartz"), 1.0);
    if (path.equals("ancient_debris") || path.equals("netherite_scrap")) {
      return scaleRange(getItemRangeByPath("netherite_ingot"), 0.25);
    }
    if (path.equals("iron_nugget")) return scaleRange(getItemRangeByPath("iron_ingot"), 1.0 / 9.0);
    if (path.equals("gold_nugget")) return scaleRange(getItemRangeByPath("gold_ingot"), 1.0 / 9.0);

    PriceRange toolMat = resolveToolMaterialRange(path, logBase, stoneBase);
    if (toolMat != null) {
      if (path.endsWith("_sword")) return combineRanges(toolMat, 2.0, stickBase, 1.0);
      if (path.endsWith("_pickaxe") || path.endsWith("_axe")) return combineRanges(toolMat, 3.0, stickBase, 2.0);
      if (path.endsWith("_shovel")) return combineRanges(toolMat, 1.0, stickBase, 2.0);
      if (path.endsWith("_hoe")) return combineRanges(toolMat, 2.0, stickBase, 2.0);
      if (path.endsWith("_helmet")) return scaleRange(toolMat, 5.0);
      if (path.endsWith("_chestplate")) return scaleRange(toolMat, 8.0);
      if (path.endsWith("_leggings")) return scaleRange(toolMat, 7.0);
      if (path.endsWith("_boots")) return scaleRange(toolMat, 4.0);
    }

    switch (path) {
      case "bread" -> { return scaleRange(getItemRangeByPath("wheat"), 3.0); }
      case "golden_carrot" -> { return combineRanges(getItemRangeByPath("carrot"), 1.0, getItemRangeByPath("gold_ingot"), 8.0 / 9.0); }
      case "golden_apple" -> { return combineRanges(getItemRangeByPath("apple"), 1.0, getItemRangeByPath("gold_ingot"), 8.0); }
      case "enchanted_golden_apple" -> { return combineRanges(getItemRangeByPath("apple"), 1.0, getItemRangeByPath("gold_ingot"), 72.0); }
      case "ender_eye" -> { return combineRanges(getItemRangeByPath("ender_pearl"), 1.0, getItemRangeByPath("blaze_rod"), 0.5); }
      case "blaze_powder" -> { return scaleRange(getItemRangeByPath("blaze_rod"), 0.5); }
      case "crying_obsidian" -> { return scaleRange(getItemRangeByPath("obsidian"), 1.5); }
      case "ender_chest" -> {
        PriceRange eye = combineRanges(getItemRangeByPath("ender_pearl"), 1.0, getItemRangeByPath("blaze_rod"), 0.5);
        return combineRanges(getItemRangeByPath("obsidian"), 8.0, eye, 1.0);
      }
      case "anvil" -> { return scaleRange(getItemRangeByPath("iron_ingot"), 31.0); }
      case "bucket" -> { return scaleRange(getItemRangeByPath("iron_ingot"), 3.0); }
      case "shears" -> { return scaleRange(getItemRangeByPath("iron_ingot"), 2.0); }
      case "shield" -> { return combineRanges(getItemRangeByPath("iron_ingot"), 1.0, logBase, 1.5); }
      case "flint_and_steel" -> { return combineRanges(getItemRangeByPath("iron_ingot"), 1.0, getItemRangeByPath("flint"), 1.0); }
      case "compass" -> { return combineRanges(getItemRangeByPath("iron_ingot"), 4.0, getItemRangeByPath("redstone"), 1.0); }
      case "clock" -> { return combineRanges(getItemRangeByPath("gold_ingot"), 4.0, getItemRangeByPath("redstone"), 1.0); }
      case "cooked_cod" -> { return scaleRange(getItemRangeByPath("cod"), 1.5); }
      case "cooked_salmon" -> { return scaleRange(getItemRangeByPath("salmon"), 1.5); }
      case "cooked_chicken" -> { return scaleRange(getItemRangeByPath("chicken"), 1.5); }
      case "baked_potato" -> { return scaleRange(getItemRangeByPath("potato"), 1.5); }
      case "dried_kelp" -> { return scaleRange(getItemRangeByPath("kelp"), 1.5); }
    }

    return null;
  }

  private PriceRange resolveToolMaterialRange(String path, PriceRange logBase, PriceRange stoneBase) {
    if (path.startsWith("netherite_")) {
      PriceRange diamond = getItemRangeByPath("diamond");
      PriceRange netherite = getItemRangeByPath("netherite_ingot");
      if (netherite != null) {
        return combineRanges(diamond, 1.0, netherite, 0.35);
      }
    }
    if (path.startsWith("diamond_")) return getItemRangeByPath("diamond");
    if (path.startsWith("golden_")) return getItemRangeByPath("gold_ingot");
    if (path.startsWith("iron_")) return getItemRangeByPath("iron_ingot");
    if (path.startsWith("copper_")) return getItemRangeByPath("copper_ingot");
    if (path.startsWith("stone_")) return stoneBase;
    if (path.startsWith("wooden_")) return scaleRange(logBase, 0.25);
    return null;
  }

  private static boolean isWoodVariant(String path) {
    return path.startsWith("oak_") || path.startsWith("spruce_") || path.startsWith("birch_")
            || path.startsWith("jungle_") || path.startsWith("acacia_") || path.startsWith("dark_oak_")
            || path.startsWith("mangrove_") || path.startsWith("cherry_") || path.startsWith("pale_oak_")
            || path.startsWith("bamboo_") || path.startsWith("crimson_") || path.startsWith("warped_");
  }

  private static boolean isStoneVariant(String path) {
    return path.contains("stone") || path.contains("granite") || path.contains("andesite")
            || path.contains("diorite") || path.contains("deepslate") || path.contains("tuff")
            || path.contains("blackstone") || path.contains("basalt") || path.contains("brick");
  }

  private PriceRange aggregateRangeFromPeers(List<ShopItem> peers) {
    List<Long> minPrices = new ArrayList<>();
    List<Long> maxPrices = new ArrayList<>();

    for (ShopItem peer : peers) {
      if (peer.isDynamic()) {
        minPrices.add(peer.minPrice);
        maxPrices.add(peer.maxPrice);
      } else {
        long fixed = peer.price > 0L ? peer.price : Math.max(1L, peer.minPrice);
        minPrices.add(fixed);
        long doubled = (fixed > MAX_SHOP_PRICE_HAO / 2L) ? MAX_SHOP_PRICE_HAO : Math.round(fixed * 2.0);
        maxPrices.add(Math.max(fixed + 1L, doubled));
      }
    }

    long medMin = Math.max(1L, medianOf(minPrices));
    long medMax = Math.max(medMin + 1L, medianOf(maxPrices));
    return cleanRange(medMin, medMax);
  }

  private static PriceRange cleanRange(long rawMinHao, long rawMaxHao) {
    long min = Math.min(MAX_SHOP_PRICE_HAO - 1L, roundToCleanHao(Math.max(1L, rawMinHao)));
    long max = Math.min(MAX_SHOP_PRICE_HAO, roundToCleanHao(Math.max(min + 1L, rawMaxHao)));
    if (max <= min) {
      long doubled = (min > MAX_SHOP_PRICE_HAO / 2L) ? MAX_SHOP_PRICE_HAO : Math.round(min * 2.0);
      max = Math.min(MAX_SHOP_PRICE_HAO, roundToCleanHao(Math.max(min + 1L, doubled)));
      if (max <= min) {
        max = Math.min(MAX_SHOP_PRICE_HAO, min + 1L);
      }
    }
    return new PriceRange(min, max);
  }

  private static long roundToCleanHao(long rawHao) {
    if (rawHao <= 10L) return Math.max(1L, rawHao);
    if (rawHao < 100L) return Math.max(10L, Math.round(rawHao / 5.0) * 5L);
    if (rawHao < 1_000L) return Math.round(rawHao / 10.0) * 10L;
    if (rawHao < 10_000L) return Math.round(rawHao / 100.0) * 100L;
    if (rawHao < 100_000L) return Math.round(rawHao / 1_000.0) * 1_000L;
    if (rawHao < 1_000_000L) return Math.round(rawHao / 10_000.0) * 10_000L;
    return Math.round(rawHao / 100_000.0) * 100_000L;
  }

  private static long medianOf(List<Long> values) {
    if (values.isEmpty()) return 100L;
    values.sort(Comparator.naturalOrder());
    int mid = values.size() / 2;
    if (values.size() % 2 == 1) {
      return values.get(mid);
    }
    long a = values.get(mid - 1);
    long b = values.get(mid);
    return a + (b - a) / 2L;
  }

  private static String extractFamilySuffix(String path) {
    if (path.endsWith("_helmet") || path.endsWith("_cap")) return "armor_head";
    if (path.endsWith("_chestplate") || path.endsWith("_tunic")) return "armor_chest";
    if (path.endsWith("_leggings") || path.endsWith("_pants")) return "armor_legs";
    if (path.endsWith("_boots")) return "armor_feet";
    if (path.endsWith("_sword")) return "tool_sword";
    if (path.endsWith("_pickaxe")) return "tool_pickaxe";
    if (path.endsWith("_axe")) return "tool_axe";
    if (path.endsWith("_shovel")) return "tool_shovel";
    if (path.endsWith("_hoe")) return "tool_hoe";

    if (path.endsWith("_log") || path.endsWith("_wood") || path.endsWith("_stem") || path.endsWith("_hyphae")) {
      return "block_log";
    }
    if (path.endsWith("_planks")) return "block_planks";
    if (path.endsWith("_stairs")) return "block_stairs";
    if (path.endsWith("_slab")) return "block_slab";
    if (path.endsWith("_wall")) return "block_wall";
    if (path.endsWith("_fence") || path.endsWith("_fence_gate")) return "block_fence";
    if (path.endsWith("_door") || path.endsWith("_trapdoor")) return "block_door";
    if (path.endsWith("_bricks") || path.endsWith("_brick")) return "block_bricks";
    if (path.endsWith("_wool")) return "block_wool";
    if (path.endsWith("_carpet")) return "block_carpet";
    if (path.endsWith("_terracotta")) return "block_terracotta";
    if (path.endsWith("_concrete") || path.endsWith("_concrete_powder")) return "block_concrete";
    if (path.endsWith("_glass") || path.endsWith("_glass_pane")) return "block_glass";
    if (path.endsWith("_leaves")) return "block_leaves";
    if (path.endsWith("_sapling")) return "block_sapling";

    if (path.endsWith("_ore")) return "mat_ore";
    if (path.endsWith("_ingot")) return "mat_ingot";
    if (path.endsWith("_nugget")) return "mat_nugget";
    if (path.endsWith("_bucket")) return "item_bucket";
    if (path.endsWith("_seeds")) return "food_seeds";
    if (path.endsWith("_spawn_egg")) return "special_spawn_egg";
    if (path.endsWith("_music_disc") || path.startsWith("music_disc_")) return "special_disc";

    int lastUnderscore = path.lastIndexOf('_');
    return lastUnderscore > 0 ? path.substring(lastUnderscore) : "";
  }

  private static String extractMaterialPrefix(String path) {
    String normalized = path;
    String[] modifiers = {"stripped_", "chiseled_", "cracked_", "polished_", "smooth_", "raw_", "deepslate_", "waxed_", "oxidized_", "weathered_", "exposed_"};
    for (String mod : modifiers) {
      if (normalized.startsWith(mod)) {
        normalized = normalized.substring(mod.length());
      }
    }

    int firstUnderscore = normalized.indexOf('_');
    if (firstUnderscore <= 0) return "";
    String prefix = normalized.substring(0, firstUnderscore);

    return switch (prefix) {
      case "white", "orange", "magenta", "light", "yellow", "lime", "pink",
           "gray", "cyan", "purple", "blue", "brown", "green", "red", "black" -> "";
      default -> prefix;
    };
  }

  private void renderPage() {
    List<ShopItem> filtered = ShopConfigManager.SHOP_ITEMS.stream()
            .filter(item -> "all".equals(categoryFilter) || item.category.equalsIgnoreCase(categoryFilter))
            .collect(Collectors.toList());

    int maxPages = Math.max(1, (int) Math.ceil((double) filtered.size() / ITEMS_PER_PAGE));
    if (currentPage >= maxPages) currentPage = maxPages - 1;
    if (currentPage < 0) currentPage = 0;

    String modeText = KyoLang.tr(this.player, mode.langKey);
    this.setTitle(Component.literal(KyoLang.tr(
            this.player, "admin.shop.title",
            "{mode}", modeText,
            "{page}", String.valueOf(currentPage + 1),
            "{total}", String.valueOf(maxPages)
    )).withStyle(mode.color, ChatFormatting.BOLD));

    for (int i = 0; i < this.getSize(); i++) {
      this.clearSlot(i);
    }

    int startIndex = currentPage * ITEMS_PER_PAGE;
    int endIndex = Math.min(startIndex + ITEMS_PER_PAGE, filtered.size());

    for (int i = startIndex; i < endIndex; i++) {
      ShopItem shopItem = filtered.get(i);
      boolean isDynamic = shopItem.price <= 0L && shopItem.maxPrice > shopItem.minPrice;
      long refPrice = shopItem.minPrice > 0L ? shopItem.minPrice : shopItem.price;
      long sellHao = (long) Math.max(1L, refPrice * 0.10);
      String stepStr = KyoLang.formatMoney(this.player, getCurrentStepHao());

      GuiElementBuilder builder = GuiElementBuilder.from(new ItemStack(shopItem.item))
              .glow(isDynamic)
              .addLoreLine(Component.literal(KyoLang.tr(this.player, "admin.shop.item.id", "{id}", shopItem.id))
                      .withStyle(ChatFormatting.DARK_GRAY))
              .addLoreLine(Component.literal(KyoLang.tr(this.player, "admin.shop.item.category", "{category}", getCategoryLabel(shopItem.category)))
                      .withStyle(ChatFormatting.LIGHT_PURPLE))
              .addLoreLine(Component.empty());

      if (isDynamic) {
        builder.addLoreLine(Component.literal(KyoLang.tr(this.player, "admin.shop.item.type_dynamic"))
                .withStyle(ChatFormatting.AQUA));
        builder.addLoreLine(Component.literal(KyoLang.tr(
                this.player, "admin.shop.item.dynamic_range",
                "{min}", KyoLang.formatMoney(this.player, shopItem.minPrice),
                "{max}", KyoLang.formatMoney(this.player, shopItem.maxPrice),
                "{current}", KyoLang.formatMoney(this.player, shopItem.getCurrentPrice())
        )).withStyle(ChatFormatting.GOLD));
      } else {
        long fixedHao = shopItem.price > 0L ? shopItem.price : shopItem.minPrice;
        builder.addLoreLine(Component.literal(KyoLang.tr(this.player, "admin.shop.item.type_fixed"))
                .withStyle(ChatFormatting.GREEN));
        builder.addLoreLine(Component.literal(KyoLang.tr(
                this.player, "admin.shop.item.fixed_price",
                "{price}", KyoLang.formatMoney(this.player, fixedHao)
        )).withStyle(ChatFormatting.GOLD));
      }

      builder.addLoreLine(Component.literal(KyoLang.tr(
              this.player, "admin.shop.item.sell_value",
              "{sell}", KyoLang.formatMoney(this.player, sellHao)
      )).withStyle(ChatFormatting.GRAY));
      builder.addLoreLine(Component.empty());

      switch (mode) {
        case EDIT_PRICE -> builder.addLoreLine(Component.literal(KyoLang.tr(this.player, "admin.shop.item.hint_price", "{step}", stepStr))
                .withStyle(ChatFormatting.YELLOW));
        case EDIT_DYNAMIC -> builder.addLoreLine(Component.literal(KyoLang.tr(this.player, "admin.shop.item.hint_dynamic", "{step}", stepStr))
                .withStyle(ChatFormatting.AQUA));
        case EDIT_CATEGORY -> builder.addLoreLine(Component.literal(KyoLang.tr(this.player, "admin.shop.item.hint_category"))
                .withStyle(ChatFormatting.LIGHT_PURPLE));
        case DELETE -> builder.addLoreLine(Component.literal(KyoLang.tr(this.player, "admin.shop.item.hint_delete"))
                .withStyle(ChatFormatting.RED, ChatFormatting.BOLD));
      }

      builder.setCallback((idx, clickType, action, gui) -> handleItemClick(shopItem, clickType));
      this.setSlot(i - startIndex, builder);
    }

    // Thanh công cụ hàng đáy (45 -> 53)
    for (int slot = 45; slot < 54; slot++) {
      this.setSlot(slot, GuiElementBuilder.from(new ItemStack(Items.GLASS_PANE)).setName(Component.empty()));
    }

    // Slot 45: Bộ Lọc 6 Danh Mục + Tất Cả
    this.setSlot(45, GuiElementBuilder.from(new ItemStack(Items.HOPPER))
            .setName(Component.literal(KyoLang.tr(this.player, "admin.shop.btn.filter", "{filter}", getCategoryLabel(categoryFilter)))
                    .withStyle(ChatFormatting.AQUA, ChatFormatting.BOLD))
            .addLoreLine(Component.literal(KyoLang.tr(this.player, "admin.shop.btn.filter_lore")).withStyle(ChatFormatting.GRAY))
            .setCallback((idx, clickType, action, gui) -> {
              if (clickType.isRight) {
                categoryFilter = "all";
              } else if ("all".equals(categoryFilter)) {
                categoryFilter = CATEGORIES.getFirst();
              } else {
                int pos = CATEGORIES.indexOf(categoryFilter);
                categoryFilter = (pos < 0 || pos + 1 >= CATEGORIES.size()) ? "all" : CATEGORIES.get(pos + 1);
              }
              currentPage = 0;
              playSound(SoundEvents.UI_BUTTON_CLICK.value(), 1.0f);
              renderPage();
            }));

    // Slot 46: Trang Trước
    if (currentPage > 0) {
      this.setSlot(46, GuiElementBuilder.from(new ItemStack(Items.ARROW))
              .setName(Component.literal(KyoLang.tr(this.player, "gui.common.prev_page")).withStyle(ChatFormatting.YELLOW))
              .setCallback((idx, clickType, action, gui) -> {
                currentPage--;
                playSound(SoundEvents.UI_BUTTON_CLICK.value(), 1.0f);
                renderPage();
              }));
    }

    // Slot 47: Chọn Bước Nhảy Giá (0.01 Xu -> 10,000 Xu)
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
            .setName(Component.literal(KyoLang.tr(this.player, "admin.shop.btn.step", "{step}", KyoLang.formatMoney(this.player, getCurrentStepHao())))
                    .withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD))
            .addLoreLine(Component.literal(KyoLang.tr(this.player, "admin.shop.btn.step_lore")).withStyle(ChatFormatting.GRAY))
            .setCallback((idx, clickType, action, gui) -> {
              stepIndex = (stepIndex + 1) % PRICE_STEPS_HAO.length;
              playSound(SoundEvents.UI_BUTTON_CLICK.value(), 1.1f);
              renderPage();
            }));

    // Slot 48: Sắp Xếp Thông Minh Toàn Bộ Shop
    this.setSlot(48, GuiElementBuilder.from(new ItemStack(Items.COMPARATOR))
            .setName(Component.literal(KyoLang.tr(this.player, "admin.shop.btn.sort"))
                    .withStyle(ChatFormatting.LIGHT_PURPLE, ChatFormatting.BOLD))
            .addLoreLine(Component.literal(KyoLang.tr(this.player, "admin.shop.btn.sort_lore")).withStyle(ChatFormatting.GRAY))
            .setCallback((idx, clickType, action, gui) -> {
              if (ShopConfigManager.sortShopSmartly()) {
                this.player.sendSystemMessage(Component.literal(KyoLang.tr(this.player, "admin.shop.msg.sorted")).withStyle(ChatFormatting.LIGHT_PURPLE));
                playSound(SoundEvents.EXPERIENCE_ORB_PICKUP, 1.15f);
                refreshAllOpenGuis();
              } else {
                notifySaveFailed();
              }
            }));

    // Slot 49: Công Tắc Chế Độ Thao Tác
    this.setSlot(49, GuiElementBuilder.from(new ItemStack(mode.icon))
            .glow(mode == AdminMode.DELETE)
            .setName(Component.literal(KyoLang.tr(this.player, "admin.shop.btn.mode", "{mode}", modeText))
                    .withStyle(mode.color, ChatFormatting.BOLD))
            .addLoreLine(Component.literal(KyoLang.tr(this.player, "admin.shop.btn.mode_lore")).withStyle(ChatFormatting.GRAY))
            .setCallback((idx, clickType, action, gui) -> {
              mode = mode.next();
              playSound(SoundEvents.UI_BUTTON_CLICK.value(), 1.0f);
              renderPage();
            }));

    // Slot 50: Thông Tin Trang & Hướng Dẫn Kéo Thả
    this.setSlot(50, GuiElementBuilder.from(new ItemStack(Items.PAPER))
            .setName(Component.literal(KyoLang.tr(
                    this.player, "gui.common.page_info",
                    "{page}", String.valueOf(currentPage + 1),
                    "{total}", String.valueOf(maxPages)
            )).withStyle(ChatFormatting.WHITE, ChatFormatting.BOLD))
            .addLoreLine(Component.empty())
            .addLoreLine(Component.literal(KyoLang.tr(this.player, "admin.shop.btn.guide_line1")).withStyle(ChatFormatting.AQUA))
            .addLoreLine(Component.literal(KyoLang.tr(this.player, "admin.shop.btn.guide_line2")).withStyle(ChatFormatting.GREEN))
            .addLoreLine(Component.literal(KyoLang.tr(this.player, "admin.shop.btn.guide_line3")).withStyle(ChatFormatting.GRAY)));

    // Slot 51: Quay Biến Động Giá Ngay
    this.setSlot(51, GuiElementBuilder.from(new ItemStack(Items.SUNFLOWER))
            .setName(Component.literal(KyoLang.tr(this.player, "admin.shop.btn.roll")).withStyle(ChatFormatting.YELLOW, ChatFormatting.BOLD))
            .addLoreLine(Component.literal(KyoLang.tr(this.player, "admin.shop.btn.roll_lore")).withStyle(ChatFormatting.GRAY))
            .setCallback((idx, clickType, action, gui) -> {
              ShopConfigManager.forceRollAllPrices(this.player.level().getServer());
              this.player.sendSystemMessage(Component.literal(KyoLang.tr(this.player, "admin.shop.msg.rolled")).withStyle(ChatFormatting.YELLOW));
              playSound(SoundEvents.EXPERIENCE_ORB_PICKUP, 1.2f);
              refreshAllOpenGuis();
            }));

    // Slot 52: Hot-Reload Đồng Bộ
    this.setSlot(52, GuiElementBuilder.from(new ItemStack(Items.NETHER_STAR))
            .setName(Component.literal(KyoLang.tr(this.player, "admin.shop.btn.reload")).withStyle(ChatFormatting.AQUA, ChatFormatting.BOLD))
            .addLoreLine(Component.literal(KyoLang.tr(this.player, "admin.shop.btn.reload_lore")).withStyle(ChatFormatting.GRAY))
            .setCallback((idx, clickType, action, gui) -> {
              KyoEconomyConfig.loadConfig();
              ShopConfigManager.loadShop();
              KyoLeaderboardManager.forceUpdate(this.player.level().getServer());
              KyoEconomyAuditLog.logMarket("ADMIN_GUI_RELOAD", "by=" + this.player.getScoreboardName());
              this.player.sendSystemMessage(Component.literal(KyoLang.tr(this.player, "admin.shop.msg.reloaded")).withStyle(ChatFormatting.GREEN));
              playSound(SoundEvents.PLAYER_LEVELUP, 1.2f);
              refreshAllOpenGuis();
            }));

    // Slot 53: Trang Sau
    if (currentPage < maxPages - 1) {
      this.setSlot(53, GuiElementBuilder.from(new ItemStack(Items.ARROW))
              .setName(Component.literal(KyoLang.tr(this.player, "gui.common.next_page")).withStyle(ChatFormatting.YELLOW))
              .setCallback((idx, clickType, action, gui) -> {
                currentPage++;
                playSound(SoundEvents.UI_BUTTON_CLICK.value(), 1.0f);
                renderPage();
              }));
    }
  }

  private void handleItemClick(ShopItem shopItem, ClickType clickType) {
    long delta = getCurrentStepHao() * (clickType.shift ? 10L : 1L);
    boolean isDynamic = shopItem.price <= 0L && shopItem.maxPrice > shopItem.minPrice;

    switch (mode) {
      case EDIT_PRICE -> {
        if (!clickType.isLeft && !clickType.isRight) return;
        boolean increase = clickType.isLeft;
        boolean saved;
        if (isDynamic) {
          long newMin = Math.min(MAX_SHOP_PRICE_HAO - 1L, safeAdjustShopPrice(shopItem.minPrice, delta, increase));
          long newMax = Math.max(newMin + 1L, shopItem.maxPrice);
          saved = ShopConfigManager.upsertShopItem(shopItem.item, shopItem.name, 0L, newMin, newMax, shopItem.category);
        } else {
          long baseHao = shopItem.price > 0L ? shopItem.price : Math.max(1L, shopItem.minPrice);
          long newFixed = safeAdjustShopPrice(baseHao, delta, increase);
          saved = ShopConfigManager.upsertShopItem(shopItem.item, shopItem.name, newFixed, 0L, 0L, shopItem.category);
        }
        if (saved) {
          playSound(SoundEvents.UI_BUTTON_CLICK.value(), increase ? 1.2f : 0.9f);
          refreshAllOpenGuis();
        } else {
          notifySaveFailed();
        }
      }
      case EDIT_DYNAMIC -> {
        if (!clickType.isLeft && !clickType.isRight) return;
        boolean saved;
        if (clickType.isLeft) {
          if (isDynamic) {
            long safeMin = Math.max(1L, Math.min(MAX_SHOP_PRICE_HAO - 1L, shopItem.minPrice));
            long newMax = Math.max(safeMin + 1L, safeAdjustShopPrice(shopItem.maxPrice, delta, true));
            saved = ShopConfigManager.upsertShopItem(shopItem.item, shopItem.name, 0L, safeMin, newMax, shopItem.category);
          } else {
            long rawBase = shopItem.price > 0L ? shopItem.price : Math.max(1L, shopItem.minPrice);
            long baseHao = Math.max(1L, Math.min(MAX_SHOP_PRICE_HAO - 1L, rawBase));
            long newMax = Math.max(baseHao + 1L, safeAdjustShopPrice(baseHao, delta, true));
            saved = ShopConfigManager.upsertShopItem(shopItem.item, shopItem.name, 0L, baseHao, newMax, shopItem.category);
          }
          if (saved) {
            playSound(SoundEvents.UI_BUTTON_CLICK.value(), 1.2f);
            refreshAllOpenGuis();
          } else {
            notifySaveFailed();
          }
        } else {
          if (isDynamic) {
            if (shopItem.maxPrice - shopItem.minPrice <= delta) {
              long safeFixed = Math.max(1L, Math.min(MAX_SHOP_PRICE_HAO, shopItem.minPrice));
              saved = ShopConfigManager.upsertShopItem(shopItem.item, shopItem.name, safeFixed, 0L, 0L, shopItem.category);
            } else {
              saved = ShopConfigManager.upsertShopItem(shopItem.item, shopItem.name, 0L, shopItem.minPrice, shopItem.maxPrice - delta, shopItem.category);
            }
            if (saved) {
              playSound(SoundEvents.UI_BUTTON_CLICK.value(), 0.9f);
              refreshAllOpenGuis();
            } else {
              notifySaveFailed();
            }
          } else {
            playSound(SoundEvents.VILLAGER_NO, 0.8f);
          }
        }
      }
      case EDIT_CATEGORY -> {
        if (!clickType.isLeft && !clickType.isRight) return;
        int idx = CATEGORIES.indexOf(shopItem.category);
        if (idx < 0) idx = 0;
        int nextIdx = clickType.isLeft
                ? (idx + 1) % CATEGORIES.size()
                : (idx - 1 + CATEGORIES.size()) % CATEGORIES.size();
        String nextCat = CATEGORIES.get(nextIdx);

        if (ShopConfigManager.upsertShopItem(
                shopItem.item, shopItem.name,
                shopItem.price, shopItem.minPrice, shopItem.maxPrice,
                nextCat
        )) {
          playSound(SoundEvents.UI_BUTTON_CLICK.value(), 1.1f);
          refreshAllOpenGuis();
        } else {
          notifySaveFailed();
        }
      }
      case DELETE -> {
        if (!clickType.isLeft) return;
        Component itemName = new ItemStack(shopItem.item).getHoverName();
        if (ShopConfigManager.removeShopItem(shopItem.id)) {
          this.player.sendSystemMessage(KyoLang.formatComponents(
                  this.player, "admin.shop.msg.removed",
                  Map.of("{item}", itemName)
          ).withStyle(ChatFormatting.RED));
          playSound(SoundEvents.EXPERIENCE_ORB_PICKUP, 0.8f);
          refreshAllOpenGuis();
        } else {
          notifySaveFailed();
        }
      }
    }
  }

  @Override
  public boolean onAnyClick(int index, ClickType type, ContainerInput action) {
    if (index < 0) return super.onAnyClick(index, type, action);

    ItemStack carried = this.player.containerMenu.getCarried();
    if (index < ITEMS_PER_PAGE && !carried.isEmpty()) {
      Item item = carried.getItem();
      String itemId = BuiltInRegistries.ITEM.getKey(item).toString();
      ShopItem existing = ShopConfigManager.getShopItemById(itemId);
      String targetCategory = "all".equals(categoryFilter)
              ? (existing != null ? existing.category : detectDefaultCategory(carried))
              : categoryFilter;
      String defaultName = carried.getHoverName().getString();
      Component hoverName = carried.getHoverName().copy();

      PriceRange suggestion = suggestDynamicRangeFromShop(carried, targetCategory);

      if (type.isLeft) {
        long rawMin = (existing != null && existing.minPrice > 0L)
                ? existing.minPrice
                : (existing != null && existing.price > 0L ? existing.price : suggestion.minHao());
        long minHao = Math.max(1L, Math.min(MAX_SHOP_PRICE_HAO - 1L, rawMin));
        long rawMax = (existing != null && existing.maxPrice > minHao)
                ? existing.maxPrice
                : Math.max(minHao + 1L, suggestion.maxHao());
        long maxHao = Math.max(minHao + 1L, Math.min(MAX_SHOP_PRICE_HAO, rawMax));
        if (ShopConfigManager.upsertShopItem(item, defaultName, 0L, minHao, maxHao, targetCategory)) {
          this.player.sendSystemMessage(KyoLang.formatComponents(
                  this.player, "admin.shop.msg.added_dynamic",
                  Map.of(
                          "{item}", hoverName,
                          "{min}", KyoLang.formatMoneyComponent(this.player, minHao),
                          "{max}", KyoLang.formatMoneyComponent(this.player, maxHao)
                  ),
                  "{category}", getCategoryLabel(targetCategory)
          ).withStyle(ChatFormatting.AQUA));
          playSound(SoundEvents.AMETHYST_BLOCK_CHIME, 1.1f);
          refreshAllOpenGuis();
        } else {
          notifySaveFailed();
        }
        return true;
      } else if (type.isRight) {
        long rawFixed = (existing != null && existing.price > 0L)
                ? existing.price
                : (existing != null && existing.minPrice > 0L ? existing.minPrice : suggestion.midHao());
        long fixedHao = Math.max(1L, Math.min(MAX_SHOP_PRICE_HAO, rawFixed));
        if (ShopConfigManager.upsertShopItem(item, defaultName, fixedHao, 0L, 0L, targetCategory)) {
          this.player.sendSystemMessage(KyoLang.formatComponents(
                  this.player, "admin.shop.msg.added_fixed",
                  Map.of(
                          "{item}", hoverName,
                          "{price}", KyoLang.formatMoneyComponent(this.player, fixedHao)
                  ),
                  "{category}", getCategoryLabel(targetCategory)
          ).withStyle(ChatFormatting.GREEN));
          playSound(SoundEvents.EXPERIENCE_ORB_PICKUP, 1.1f);
          refreshAllOpenGuis();
        } else {
          notifySaveFailed();
        }
        return true;
      }
    }

    return super.onAnyClick(index, type, action);
  }

  private void notifySaveFailed() {
    this.player.sendSystemMessage(Component.literal(KyoLang.tr(this.player, "admin.shop.msg.save_failed"))
            .withStyle(ChatFormatting.RED));
    playSound(SoundEvents.VILLAGER_NO, 0.8f);
  }

  private void playSound(SoundEvent sound, float pitch) {
    this.player.level().playSound(null, this.player.blockPosition(), sound, SoundSource.MASTER, 0.6f, pitch);
  }
}