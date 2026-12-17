package kyoeconomy.lang;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerPlayer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Stream;

public class KyoLang {
  private static final Logger LOGGER = LoggerFactory.getLogger("kyoeconomy-lang");
  private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
  private static final Type MAP_TYPE = new TypeToken<LinkedHashMap<String, String>>() {}.getType();
  private static final Path LANG_DIR = FabricLoader.getInstance().getConfigDir().resolve("kyoeconomy/lang");

  private static final Set<String> OUTDATED_DEFAULTS = Set.of(
          "✔ Đã tải lại thành công Cấu hình và Giá Shop KyoEconomy!",
          "✔ Reloaded KyoEconomy shop prices and language files!",
          "✔ Đã tải lại thành công Giá Shop và Gói Ngôn Ngữ KyoEconomy!",
          "Hold an item and type /{cmd} ah sell <price_xu> to list it (supports decimals like 2.5)!",
          "• /{cmd} ah : Open the player market GUI.",
          "• /{cmd} ah sell <price_xu> : List held item in Xu (e.g. 10 or 1.5).",
          "• /{cmd} ah help : View this help menu.",
          "{player} just listed [{item}] for {money}! Type /{cmd} ah to view.",
          "Cầm vật phẩm trên tay và gõ /{cmd} ah sell <giá_xu> để treo chợ (Hỗ trợ số lẻ ví dụ: 2.5 Xu)!",
          "• /{cmd} ah : Mở giao diện chợ để mua đồ của người khác.",
          "• /{cmd} ah sell <giá_xu> : Cầm đồ trên tay, treo bán theo giá Xu (Ví dụ: 10 hoặc 1.5).",
          "• /{cmd} ah help : Xem menu hướng dẫn này.",
          "{player} vừa treo bán [{item}] giá {money}! Gõ /{cmd} ah để vào xem ngay.",
          "• /{cmd} [config] : Open the Server Shop (or Admin Shop Config).",
          "• /{cmd} [config] : Mở Cửa Hàng Máy Chủ (hoặc Quản Trị Shop).",
          "Click to cycle step (0.01 / 0.1 / 1 / 10 / 100 Xu)",
          "Bấm để đổi mức chỉnh (0.01 / 0.1 / 1 / 10 / 100 Xu)",
          "Market updated! Surge: {top_up} ({up_pct}) | Dip: {top_down} ({down_pct})",
          "Thị trường cập nhật! Tăng mạnh: {top_up} ({up_pct}) | Giảm sâu: {top_down} ({down_pct})",
          "Listed [{item}] on the Black Market for {money}!",
          "Đã treo [{item}] lên Chợ Đen thành công với giá {money}!",
          "Click to reclaim items that expired after 48h",
          "Status: Expired (48h limit reached)",
          "Your listing [{item}] expired after 48h and was moved to your Black Market mailbox!",
          "Bấm để nhận lại vật phẩm đã hết hạn sau 48 giờ",
          "Trạng thái: Hết hạn ký gửi (quá 48 giờ)",
          "Vật phẩm [{item}] treo trên Chợ Đen đã hết hạn 48 giờ và được chuyển vào Hòm Thư hoàn trả!",
          "You have {count} expired item(s) waiting in your Black Market mailbox! Type /{cmd} mail to claim.",
          "Your listing [{item}] expired after 7 days and was moved to your Black Market mailbox!",
          "Bạn có {count} vật phẩm hết hạn đang chờ nhận trong Hòm Thư Chợ Đen! Gõ /{cmd} mail để nhận lại.",
          "Vật phẩm [{item}] treo trên Chợ Đen đã hết hạn 7 ngày và được chuyển vào Hòm Thư hoàn trả!",
          "• /{cmd} [sell <price> | mail] : Open Black Market, list item, or claim mail.",
          "• /{cmd} [sell <giá_xu> | mail] : Mở Chợ Đen, treo đồ hoặc nhận đồ hết hạn.",
          "• Drag & Drop L-Click into top grid: Add Fixed Item",
          "• Drag & Drop R-Click into top grid: Add Dynamic Item",
          "• Kéo & Thả Chuột Trái vào rương trên: Thêm Giá Cố Định",
          "• Kéo & Thả Chuột Phải vào rương trên: Thêm Giá Dao Động",
          "   L-Click: Buy 1 | R-Click: Sell 1 | Shift+R-Click: Sell All",
          "   Chuột Trái: Mua 1 | Chuột Phải: Bán 1 | Shift+Phải: Bán hết",
          "Chuột Trái: +Max ({step}) | R-Click: -Max (≤Min = Cố Định)",
          "• Drag & Drop an item into top grid to list at {step}",
          "• Or Shift+Click any item in your inventory to list at {step}",
          "• Click listed items above to fine-tune their price",
          "• Kéo & Thả vật phẩm vào khung trên để treo bán với giá {step}",
          "• Hoặc Shift + Bấm món đồ dưới túi để treo nhanh với giá {step}",
          "• Bấm vào món đã treo ở khung trên để điều chỉnh giá tùy ý",
          "Returns the draft item safely back to your inventory.",
          "Cancelled draft and returned {item} to your inventory.",
          "✖ HỦY NHÁP & HOÀN TRẢ",
          "Hoàn trả vật phẩm nháp về túi đồ an toàn.",
          "Đã hủy nháp và hoàn trả {item} về túi đồ.",
          "Shop does not buy custom, renamed, or modded items to protect your valuables!",
          "Cửa hàng chặn thu mua đồ đã đổi tên, đồ có Lore hoặc đồ custom để tránh bạn bán nhầm!",
          "Protected {count} custom/renamed item stack(s) and kept them in your inventory.",
          "Đã bảo vệ và giữ lại {count} ô đồ custom/đổi tên trong túi đồ của bạn."
  );

  private static volatile Map<String, Map<String, String>> dictionaries = Map.of();

  public static void load() {
    try {
      Files.createDirectories(LANG_DIR);
    } catch (Exception e) {
      LOGGER.error("Không thể tạo thư mục ngôn ngữ: " + LANG_DIR, e);
      return;
    }

    mergeDefaultFile(LANG_DIR.resolve("en_us.json"), createDefaultEn());
    mergeDefaultFile(LANG_DIR.resolve("vi_vn.json"), createDefaultVi());

    Map<String, Map<String, String>> loadedAll = new LinkedHashMap<>();
    try (Stream<Path> files = Files.list(LANG_DIR)) {
      files.filter(path -> Files.isRegularFile(path) && path.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".json"))
              .forEach(path -> {
                String fileName = path.getFileName().toString().toLowerCase(Locale.ROOT);
                String localeKey = fileName.substring(0, fileName.length() - 5);
                Map<String, String> entries = readJsonMap(path);
                if (!entries.isEmpty()) {
                  loadedAll.put(localeKey, Collections.unmodifiableMap(entries));
                }
              });
    } catch (Exception e) {
      LOGGER.error("Lỗi khi quét thư mục ngôn ngữ: " + LANG_DIR, e);
    }

    dictionaries = Collections.unmodifiableMap(loadedAll);
  }

  public static String tr(ServerPlayer player, String key, String... replacements) {
    return trLocale(resolveLocale(player), key, replacements);
  }

  public static String tr(CommandSourceStack source, String key, String... replacements) {
    ServerPlayer player = (source != null && source.getEntity() instanceof ServerPlayer p) ? p : null;
    return tr(player, key, replacements);
  }

  public static String trLocale(String resolvedLocale, String key, String... replacements) {
    Map<String, String> primary = dictionaries.getOrDefault(resolvedLocale, dictionaries.getOrDefault("en_us", Map.of()));
    Map<String, String> fallback = dictionaries.getOrDefault("en_us", Map.of());

    String text = primary.getOrDefault(key, fallback.getOrDefault(key, key));
    for (int i = 0; i + 1 < replacements.length; i += 2) {
      text = text.replace(replacements[i], replacements[i + 1]);
    }
    return text;
  }

  public static Component trWithItem(ServerPlayer player, String key, Component itemComponent, String... replacements) {
    return formatComponents(player, key, Map.of("{item}", itemComponent), replacements);
  }

  public static MutableComponent formatComponents(ServerPlayer player, String key, Map<String, Component> componentTokens, String... replacements) {
    String template = tr(player, key, replacements);
    MutableComponent result = Component.empty();
    int cursor = 0;

    while (cursor < template.length()) {
      int earliestIndex = -1;
      String matchedToken = null;

      for (String token : componentTokens.keySet()) {
        int idx = template.indexOf(token, cursor);
        if (idx >= 0 && (earliestIndex < 0 || idx < earliestIndex)) {
          earliestIndex = idx;
          matchedToken = token;
        }
      }

      if (earliestIndex < 0) {
        result.append(Component.literal(template.substring(cursor)));
        break;
      }

      if (earliestIndex > cursor) {
        result.append(Component.literal(template.substring(cursor, earliestIndex)));
      }
      result.append(componentTokens.get(matchedToken));
      cursor = earliestIndex + matchedToken.length();
    }

    return result;
  }

  public static String formatMoney(ServerPlayer player, long totalHao) {
    return formatMoneyLocale(resolveLocale(player), totalHao);
  }

  public static String formatMoney(CommandSourceStack source, long totalHao) {
    ServerPlayer player = (source != null && source.getEntity() instanceof ServerPlayer p) ? p : null;
    return formatMoney(player, totalHao);
  }

  public static String formatMoneyLocale(String locale, long totalHao) {
    long xu = totalHao / 1000;
    long hao = totalHao % 1000;
    if (xu > 0 && hao > 0) {
      return trLocale(locale, "currency.both", "{xu}", String.format("%,d", xu), "{hao}", String.format("%,d", hao));
    }
    if (xu > 0) {
      return trLocale(locale, "currency.only_xu", "{xu}", String.format("%,d", xu));
    }
    return trLocale(locale, "currency.only_hao", "{hao}", String.format("%,d", hao));
  }

  public static MutableComponent formatMoneyComponent(ServerPlayer player, long totalHao) {
    String locale = resolveLocale(player);
    long xu = totalHao / 1000;
    long hao = totalHao % 1000;

    if (xu > 0 && hao > 0) {
      return Component.literal(trLocale(locale, "currency.part_xu_space", "{xu}", String.format("%,d", xu)))
              .withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD)
              .append(Component.literal(trLocale(locale, "currency.only_hao", "{hao}", String.format("%,d", hao)))
                      .withStyle(ChatFormatting.YELLOW));
    }
    if (xu > 0) {
      return Component.literal(trLocale(locale, "currency.only_xu", "{xu}", String.format("%,d", xu)))
              .withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD);
    }
    return Component.literal(trLocale(locale, "currency.only_hao", "{hao}", String.format("%,d", hao)))
            .withStyle(ChatFormatting.YELLOW);
  }

  public static String resolveLocale(ServerPlayer player) {
    if (player == null) {
      return dictionaries.containsKey("en_us") ? "en_us" : "default";
    }
    String raw = player.clientInformation().language();
    String lang = (raw != null && !raw.isBlank()) ? raw.toLowerCase(Locale.ROOT) : "en_us";

    if (dictionaries.containsKey(lang)) {
      return lang;
    }

    int underscore = lang.indexOf('_');
    if (underscore > 0) {
      String prefix = lang.substring(0, underscore + 1);
      for (String available : dictionaries.keySet()) {
        if (available.startsWith(prefix)) {
          return available;
        }
      }
    }

    return "en_us";
  }

  private static void mergeDefaultFile(Path file, Map<String, String> defaults) {
    Map<String, String> merged = new LinkedHashMap<>(defaults);
    boolean needsSave = !Files.exists(file);

    if (Files.exists(file)) {
      Map<String, String> existing = readJsonMap(file);
      if (!existing.isEmpty()) {
        for (String defaultKey : defaults.keySet()) {
          if (!existing.containsKey(defaultKey)) {
            needsSave = true;
          }
        }

        for (Map.Entry<String, String> entry : existing.entrySet()) {
          String key = entry.getKey();
          String oldValue = entry.getValue();

          if (!defaults.containsKey(key)) {
            needsSave = true;
            continue;
          }

          String newDefault = defaults.get(key);
          if (oldValue == null || OUTDATED_DEFAULTS.contains(oldValue)) {
            if (!Objects.equals(oldValue, newDefault)) {
              needsSave = true;
            }
          } else {
            merged.put(key, oldValue);
          }
        }
      } else {
        needsSave = true;
      }
    }

    if (needsSave) {
      Path tempFile = file.resolveSibling(file.getFileName().toString() + ".tmp");
      try {
        try (BufferedWriter writer = Files.newBufferedWriter(tempFile, StandardCharsets.UTF_8)) {
          GSON.toJson(merged, writer);
          writer.flush();
        }
        try {
          Files.move(tempFile, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException ignored) {
          Files.move(tempFile, file, StandardCopyOption.REPLACE_EXISTING);
        }
      } catch (Exception e) {
        try {
          Files.deleteIfExists(tempFile);
        } catch (Exception suppressed) {
          e.addSuppressed(suppressed);
        }
        LOGGER.error("Lỗi khi ghi file ngôn ngữ mặc định: " + file.getFileName(), e);
      }
    }
  }

  private static Map<String, String> readJsonMap(Path file) {
    try (BufferedReader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
      Map<String, String> loaded = GSON.fromJson(reader, MAP_TYPE);
      return loaded != null ? loaded : new LinkedHashMap<>();
    } catch (Exception e) {
      LOGGER.error("Lỗi khi đọc file ngôn ngữ: " + file.getFileName(), e);
      return new LinkedHashMap<>();
    }
  }

  private static Map<String, String> createDefaultEn() {
    Map<String, String> map = new LinkedHashMap<>();
    // Currency
    map.put("currency.both", "{xu} Xu {hao} Hao");
    map.put("currency.part_xu_space", "{xu} Xu ");
    map.put("currency.only_xu", "{xu} Xu");
    map.put("currency.only_hao", "{hao} Hao");
    map.put("currency.compact_xu", "{amount} Xu");

    // Command Errors
    map.put("cmd.error.invalid_number", "Invalid amount '{input}'! Enter a number (e.g. 10 or 1.5).");
    map.put("cmd.error.nan_or_inf", "Invalid currency value!");
    map.put("cmd.error.min_amount", "Minimum amount must be {min} Xu!");
    map.put("cmd.error.self_pay", "You cannot transfer money to yourself!");
    map.put("cmd.error.not_enough_money", "You do not have enough balance for this transaction!");

    // /bal
    map.put("cmd.bal.self", "Your balance: ");
    map.put("cmd.bal.other", "{player}'s balance: ");

    // /pay
    map.put("cmd.pay.sent", "Sent {money} to {player}");
    map.put("cmd.pay.received", "You received {money} from {player}");

    // /eco (Admin)
    map.put("cmd.eco.reload", "✔ Reloaded KyoEconomy config, shop prices, and language files!");
    map.put("cmd.eco.add", "Added {money} to {player}");
    map.put("cmd.eco.remove", "Removed {money} from {player}");
    map.put("cmd.eco.set", "Set {player}'s balance to {money}");

    // /ah messages
    map.put("cmd.ah.error.max_listings", "You have reached the maximum of {max} active listings! Reclaim or wait for items to sell.");
    map.put("cmd.ah.sell.success", "Listed [{item}] on the Black Market for {money} ({used}/{max} slots used)!");
    map.put("cmd.ah.sell.broadcast.prefix", "[Black Market] ");
    map.put("cmd.ah.sell.broadcast.body", "{player} just listed [{item}] for {money}! Type /{cmd} to view.");

    // /eco help
    map.put("cmd.help.header", "=== KYO ECONOMY COMMANDS ===");
    map.put("cmd.help.bal", "• /{cmd} [player] : Check your or another player's balance.");
    map.put("cmd.help.pay", "• /{cmd} <player> <amount> : Transfer Xu to another player.");
    map.put("cmd.help.shop", "• /{cmd} : Open the Server Shop.");
    map.put("cmd.help.ah", "• /{cmd} [mail] : Open the Player Black Market (Buy, Sell & Mailbox).");
    map.put("cmd.help.admin", "• /{cmd} <config | add | remove | set | reload> : Admin controls.");

    // Shop Broadcasts & Leaderboard
    map.put("shop.broadcast.prefix", "[Server Shop] ");
    map.put("shop.broadcast.price_fluctuation", "The market just fluctuated! Item prices have been updated.");
    map.put("shop.broadcast.market_rumor.1", "Rumor has it merchants are scrambling for {top_up}, while {top_down} is piling up in the stalls...");
    map.put("shop.broadcast.market_rumor.2", "Whispers in the market say {top_up} has grown scarce tonight, whereas {top_down} can be found at a bargain...");
    map.put("shop.broadcast.market_rumor.3", "Caravans report surging demand for {top_up}, while {top_down} seems to have lost favor among buyers...");
    map.put("shop.broadcast.market_rumor_single", "Word around town is that prices for {item} just shifted noticeably at the market...");
    map.put("leaderboard.rank.1", "✦ 👑 [TYCOON] ✦ ");
    map.put("leaderboard.rank.2", "✧ 🌟 [MAGNATE] ✧ ");
    map.put("leaderboard.rank.3", "🔸 💎 [MERCHANT] 🔸 ");
    map.put("leaderboard.rank.4", "🔹 ⚜ [MOGUL] 🔹 ");
    map.put("leaderboard.rank.5", "▪ 🪙 [WEALTHY] ▪ ");

    // Common GUI
    map.put("gui.common.prev_page", "Previous Page");
    map.put("gui.common.next_page", "Next Page");
    map.put("gui.common.page_info", "Page {page} / {total}");

    // Player Shop GUI - Categories (6 Tabs)
    map.put("gui.shop.menu.title", "Server Shop Categories");
    map.put("gui.shop.menu.blocks.name", "🧱 Building & Landscape Blocks");
    map.put("gui.shop.menu.blocks.lore", "Category: Wood, stone, dirt, sand, glass...");
    map.put("gui.shop.menu.food.name", "🍎 Farming & Food");
    map.put("gui.shop.menu.food.lore", "Category: Wheat, meat, crops, seeds...");
    map.put("gui.shop.menu.materials.name", "⚙️ Crafting Materials");
    map.put("gui.shop.menu.materials.lore", "Category: Flint, ingots, raw ores, components...");
    map.put("gui.shop.menu.equipment.name", "🛡️ Weapons & Armor");
    map.put("gui.shop.menu.equipment.lore", "Category: Armor sets, swords, tools...");
    map.put("gui.shop.menu.mob_drops.name", "💀 Monster Loot & Drops");
    map.put("gui.shop.menu.mob_drops.lore", "Category: Rotten flesh, bones, gunpowder, ender pearls...");
    map.put("gui.shop.menu.special.name", "🌟 Special & Rare Items");
    map.put("gui.shop.menu.special.lore", "Category: Heart of the Sea, enchanted books...");

    // Player Shop GUI - Category Page
    map.put("gui.shop.page.title_prefix", "Shop ➔ ");
    map.put("gui.shop.cat.blocks", "Building Blocks");
    map.put("gui.shop.cat.food", "Farming & Food");
    map.put("gui.shop.cat.materials", "Crafting Materials");
    map.put("gui.shop.cat.equipment", "Weapons & Armor");
    map.put("gui.shop.cat.mob_drops", "Monster Loot");
    map.put("gui.shop.cat.special", "Special & Rare");
    map.put("gui.shop.item.buy_price", "Buy Price: ");
    map.put("gui.shop.item.sell_price", "Base Sell Price: ");
    map.put("gui.shop.item.shop_interact_header", "🛒 Shop Controls (Top Grid):");
    map.put("gui.shop.item.shop_interact_hint", "   L-Click: Buy 1 | Shift+L-Click: Buy Stack | R-Click: Sell 1 | Shift+R-Click: Sell All");
    map.put("gui.shop.item.inv_interact_header", "⚡ Inventory Quick Actions (Bottom Grid):");
    map.put("gui.shop.item.inv_interact_hint", "   R-Click: Appraise Value | Shift+R-Click: QUICK SELL");
    map.put("gui.shop.btn.back.name", "🔙 Back to Categories");
    map.put("gui.shop.btn.back.lore", "Click to return to the category selection lobby.");

    // Player Shop GUI - Messages & Appraisal
    map.put("gui.shop.msg.drag_sold", "Purchased {count}x {item} from cursor, credited {money}!");
    map.put("gui.shop.msg.not_accepted", "This item is not bought by the Server Shop!");
    map.put("gui.shop.msg.custom_item_blocked", "Shop does not buy custom, renamed, Lore, or filled container items to protect your valuables!");
    map.put("gui.shop.msg.custom_item_skipped", "Protected {count} custom, renamed, or filled container stack(s) and kept them in your inventory.");
    map.put("gui.shop.msg.item_unavailable", "This item is no longer available in the Server Shop!");
    map.put("gui.shop.msg.price_changed", "Shop price just updated ({old} -> {new})! Purchase cancelled for your safety.");
    map.put("gui.shop.msg.buy_inventory_full", "Your inventory does not have enough space for this purchase!");
    map.put("gui.shop.msg.balance_full", "Your balance is near the maximum limit! Sale cancelled to protect your items.");
    map.put("gui.shop.msg.inv_sold", "Quick-sold {count}x {item}, earned {money}!");
    map.put("gui.shop.appraise.header", "------- 🔍 BASIC APPRAISAL RESULT -------");
    map.put("gui.shop.appraise.item", "Item: {item}");
    map.put("gui.shop.appraise.base", "• Base scrap value (1x): {money}");
    map.put("gui.shop.appraise.durability", "• Remaining durability: {percent}%");
    map.put("gui.shop.appraise.durability_low", "• Remaining durability: {percent}% (Enchant bonus voided below 20%)");
    map.put("gui.shop.appraise.enchant", "• Enchantment bonus (1x): {money}");
    map.put("gui.shop.appraise.total", "➡ Total estimated buyback for ONE item: {money}");
    map.put("gui.shop.appraise.custom_warning", "⚠ Note: Custom, renamed, Lore, or filled container items are blocked from selling!");
    map.put("gui.shop.appraise.footer", "--------------------------------------------");
    map.put("gui.shop.msg.sell_one_success", "Sold 1x {item}, earned {money}!");
    map.put("gui.shop.msg.sell_not_found", "You do not have this item in your inventory to sell!");
    map.put("gui.shop.msg.sell_all_success", "Bulk-sold {count}x {item}, earned {money}!");
    map.put("gui.shop.msg.sell_all_not_found", "You do not have this item in your inventory to sell in bulk!");
    map.put("gui.shop.msg.buy_success", "Purchased {count}x {item} for {money}!");
    map.put("gui.shop.msg.buy_not_enough", "You do not have enough {money} to purchase this item!");

    // Admin Shop Config GUI (/eco config)
    map.put("admin.shop.title", "Shop Config ({mode}) [{page}/{total}]");
    map.put("admin.shop.mode.edit_price", "Edit Base/Min");
    map.put("admin.shop.mode.edit_dynamic", "Edit Max/Dynamic");
    map.put("admin.shop.mode.edit_category", "Set Category");
    map.put("admin.shop.mode.delete", "Quick Delete");
    map.put("admin.shop.filter.all", "All Categories");
    map.put("admin.shop.item.id", "ID: {id}");
    map.put("admin.shop.item.category", "Category: {category}");
    map.put("admin.shop.item.type_fixed", "Pricing: Fixed Price");
    map.put("admin.shop.item.type_dynamic", "Pricing: Dynamic Market");
    map.put("admin.shop.item.fixed_price", "Price: {price}");
    map.put("admin.shop.item.dynamic_range", "Range: {min} - {max} (Now: {current})");
    map.put("admin.shop.item.sell_value", "Buyback (10%): {sell}");
    map.put("admin.shop.item.hint_price", "L-Click: +{step} | R-Click: -{step} | Shift: ±10x");
    map.put("admin.shop.item.hint_dynamic", "L-Click: +Max ({step}) | R-Click: -Max (≤Min = Fixed)");
    map.put("admin.shop.item.hint_category", "L-Click: Next Category | R-Click: Previous Category");
    map.put("admin.shop.item.hint_delete", "Click to REMOVE this item from shop.json!");
    map.put("admin.shop.btn.filter", "Filter: {filter}");
    map.put("admin.shop.btn.filter_lore", "L-Click: Next Tab | R-Click: Show All (Also sets Drag-Drop target)");
    map.put("admin.shop.btn.step", "Price Step: {step}");
    map.put("admin.shop.btn.step_lore", "Click to cycle step (0.01 / 0.1 / 1 / 10 / 100 / 1k / 10k Xu)");
    map.put("admin.shop.btn.sort", "Smart Sort Shop");
    map.put("admin.shop.btn.sort_lore", "Click to organize all items by Material Set & Price Tier");
    map.put("admin.shop.btn.mode", "Active Mode: {mode}");
    map.put("admin.shop.btn.mode_lore", "Click to switch: Base Price / Dynamic Max / Category / Delete");
    map.put("admin.shop.btn.guide_line1", "• Drag & Drop L-Click into top grid: Add Dynamic Item (Auto-Priced)");
    map.put("admin.shop.btn.guide_line2", "• Drag & Drop R-Click into top grid: Add Fixed Item");
    map.put("admin.shop.btn.guide_line3", "• Inventory clicks below stay safe while sorting");
    map.put("admin.shop.btn.roll", "Roll Market Prices Now");
    map.put("admin.shop.btn.roll_lore", "Click to immediately re-roll all dynamic item prices");
    map.put("admin.shop.btn.reload", "Hot-Reload Config & Lang");
    map.put("admin.shop.btn.reload_lore", "Click to reload commands.json, shop.json, and lang files");
    map.put("admin.shop.msg.added_fixed", "[Shop Admin] Added {item} as Fixed Price ({price}) in [{category}]!");
    map.put("admin.shop.msg.added_dynamic", "[Shop Admin] Added {item} as Dynamic ({min} - {max}) in [{category}]!");
    map.put("admin.shop.msg.removed", "[Shop Admin] Removed {item} from shop.json!");
    map.put("admin.shop.msg.sorted", "[Shop Admin] Reorganized shop items by material family and price tier!");
    map.put("admin.shop.msg.rolled", "[Shop Admin] Re-rolled all dynamic market prices!");
    map.put("admin.shop.msg.reloaded", "[Shop Admin] Reloaded all configs and language files!");
    map.put("admin.shop.msg.save_failed", "[Shop Admin] Failed to save shop.json! Check server console logs.");

    // Black Market GUI (/ah)
    map.put("gui.ah.hub.title", "Player Black Market");
    map.put("gui.ah.hub.buy.name", "🛒 Browse Market (Buy)");
    map.put("gui.ah.hub.buy.lore1", "View and buy items listed by other players.");
    map.put("gui.ah.hub.buy.lore2", "Currently available: {count} item(s)");
    map.put("gui.ah.hub.sell.name", "💰 My Stall (Sell & Price)");
    map.put("gui.ah.hub.sell.lore1", "Drop items directly into your stall and adjust prices visually.");
    map.put("gui.ah.hub.sell.lore2", "Active slots: {used}/{max}");
    map.put("gui.ah.hub.mail.name", "📦 Expired Mailbox ({count})");
    map.put("gui.ah.hub.mail.lore1", "Reclaim unsold items returned after 7 days.");
    map.put("gui.ah.btn.back_hub", "🔙 Back to Black Market Hub");
    map.put("gui.ah.buy.title", "Black Market ➔ Browse Listings");
    map.put("gui.ah.sell.title", "My Market Stall ({used}/{max} Slots)");
    map.put("gui.ah.sell.mode_price", "Edit Price");
    map.put("gui.ah.sell.mode_reclaim", "Quick Reclaim");
    map.put("gui.ah.sell.btn_step", "Price Step: {step}");
    map.put("gui.ah.sell.btn_step_lore1", "Sets initial price for new listings & click step.");
    map.put("gui.ah.sell.btn_step_lore2", "Click to cycle (0.01 / 0.1 / 1 / 10 / 100 / 1k / 10k Xu)");
    map.put("gui.ah.sell.btn_mode", "Click Mode: {mode}");
    map.put("gui.ah.sell.btn_mode_lore", "Click to switch between Edit Price & Quick Reclaim");
    map.put("gui.ah.sell.hint_price", "L-Click: +{step} | R-Click: -{step} | Shift: ±10x");
    map.put("gui.ah.sell.hint_quick_reclaim", "Middle-Click / Q: Reclaim item");
    map.put("gui.ah.sell.draft_exists", "You already have a draft item! Confirm or cancel it before adding another.");
    map.put("gui.ah.sell.draft_staged", "Staged {item} as draft at {money}. Adjust the price, then click Confirm to list!");
    map.put("gui.ah.sell.draft_header", "● DRAFT (Not listed yet)");
    map.put("gui.ah.sell.draft_hint_price", "L-Click: +{step} | R-Click: -{step} (Shift x10)");
    map.put("gui.ah.sell.draft_empty_name", "Draft Slot (Empty)");
    map.put("gui.ah.sell.draft_empty_lore", "Drag an item into the top grid or Shift+Click in your inventory to stage it safely.");
    map.put("gui.ah.sell.btn_confirm", "✔ CONFIRM & LIST ITEM");
    map.put("gui.ah.sell.btn_confirm_lore1", "Listing Price: {money}");
    map.put("gui.ah.sell.btn_confirm_lore2", "Duration: 7 days | Market tax: 5% when sold.");
    map.put("gui.ah.sell.btn_cancel", "✖ CANCEL DRAFT");
    map.put("gui.ah.sell.btn_cancel_lore", "Cancels the draft (the item stays safely in your inventory).");
    map.put("gui.ah.sell.draft_returned", "Cancelled draft for {item} (still safely in your inventory).");
    map.put("gui.ah.sell.draft_missing", "Could not find the matching {item} in your inventory! Draft cancelled.");
    map.put("gui.ah.sell.draft_no_space", "Not enough space in your inventory to put back the held item for drafting.");
    map.put("gui.ah.sell.guide_title", "How to List & Price Items");
    map.put("gui.ah.sell.guide_line1", "• Drag & Drop into top grid to stage a draft at {step}");
    map.put("gui.ah.sell.guide_line2", "• Or Shift+Click in your inventory to stage a draft at {step}");
    map.put("gui.ah.sell.guide_line3", "• Adjust price at the Draft slot, then click Confirm to list");
    map.put("gui.ah.lore.seller", "Seller: {player}");
    map.put("gui.ah.lore.price", "Price: {money}");
    map.put("gui.ah.lore.expires", "Expires in: {time}");
    map.put("gui.ah.time_left_days", "{days}d {hours}h");
    map.put("gui.ah.time_left", "{hours}h {minutes}m");
    map.put("gui.ah.lore.own_item", "Click: Reclaim this item");
    map.put("gui.ah.lore.click_buy", "Left-Click: Buy item");
    map.put("gui.ah.filter.all", "All Categories");
    map.put("gui.ah.filter.equipment", "Weapons & Armor");
    map.put("gui.ah.filter.blocks", "Building Blocks");
    map.put("gui.ah.filter.food", "Farming & Food");
    map.put("gui.ah.filter.materials", "Materials & Drops");
    map.put("gui.ah.filter.special", "Rare & Other");
    map.put("gui.ah.sort.newest", "Newest First");
    map.put("gui.ah.sort.price_asc", "Price: Low ➔ High");
    map.put("gui.ah.sort.price_desc", "Price: High ➔ Low");
    map.put("gui.ah.sort.expiring", "Expiring Soon");
    map.put("gui.ah.btn.filter", "Filter: {filter}");
    map.put("gui.ah.btn.filter_lore", "L-Click: Next Category | R-Click: Show All");
    map.put("gui.ah.btn.sort", "Sort: {sort}");
    map.put("gui.ah.btn.sort_lore", "Click to cycle sorting order");
    map.put("gui.ah.btn.mailbox", "Expired Mailbox ({count})");
    map.put("gui.ah.btn.mailbox_lore", "Click to reclaim items returned after 7 days");
    map.put("gui.ah.btn.mailbox_warn", "⚠ Held for 7 days only before permanent deletion!");
    map.put("gui.ah.mail.title", "Expired Items Mailbox ({count})");
    map.put("gui.ah.mail.expired_note", "Status: Unsold (returned after 7 days)");
    map.put("gui.ah.mail.vanish_in", "Permanently vanishes in: {time}");
    map.put("gui.ah.mail.click_claim", "Left-Click: Reclaim to inventory");
    map.put("gui.ah.mail.warning_title", "⚠ Mailbox Retention Policy");
    map.put("gui.ah.mail.warning_line1", "Items here are kept for 7 days only.");
    map.put("gui.ah.mail.warning_line2", "Unclaimed items vanish permanently!");
    map.put("gui.ah.mail.btn_claim_all", "Claim All ({count} items)");
    map.put("gui.ah.mail.claimed_one", "Reclaimed {item} from your mailbox!");
    map.put("gui.ah.mail.claimed_all", "Reclaimed all {count} expired items from your mailbox!");
    map.put("gui.ah.mail.claimed_all_partial", "Claimed {claimed} item(s). {skipped} item(s) kept in Mailbox because your inventory is full!");
    map.put("gui.ah.mail.inventory_full", "Inventory full! Your item stays safely in the Mailbox.");
    map.put("gui.ah.mail.login_notify", "You have {count} item(s) waiting in your Black Market mailbox (oldest vanishes in {time})! Type /{cmd} mail to claim.");
    map.put("gui.ah.offline_sales.notify", "While you were offline, you sold {count} item(s) on the Black Market and earned {money} (after 5% tax)!");
    map.put("gui.ah.mail.permanently_lost", "Your unclaimed item [{item}] exceeded the 7-day mailbox limit and vanished permanently!");
    map.put("gui.ah.msg.expired_to_mail", "Your listing [{item}] expired after 7 days and moved to your mailbox! Claim it via /{cmd} mail within 7 days before it vanishes.");
    map.put("gui.ah.broadcast.prefix", "[Black Market] ");
    map.put("gui.ah.buy.already_sold", "This item was already purchased or removed!");
    map.put("gui.ah.buy.price_changed", "Listing price changed ({old} -> {new})! Purchase cancelled for your safety.");
    map.put("gui.ah.buy.inventory_full", "Your inventory does not have enough space for this item!");
    map.put("gui.ah.buy.seller_balance_full", "Seller's balance is at maximum limit! Purchase cancelled safely.");
    map.put("gui.ah.buy.success_buyer", "You purchased {item} for {money}!");
    map.put("gui.ah.buy.success_seller", "Your {item} was sold! Price: {money} (5% tax deducted, net received: {net_money})");
    map.put("gui.ah.buy.not_enough", "You do not have enough {money} to buy this item!");
    map.put("gui.ah.reclaim.inventory_full", "Your inventory does not have enough space to reclaim this item!");
    map.put("gui.ah.reclaim.success", "Reclaimed listed {item} successfully!");

    return map;
  }

  private static Map<String, String> createDefaultVi() {
    Map<String, String> map = new LinkedHashMap<>();
    // Tiền tệ
    map.put("currency.both", "{xu} Xu {hao} Hào");
    map.put("currency.part_xu_space", "{xu} Xu ");
    map.put("currency.only_xu", "{xu} Xu");
    map.put("currency.only_hao", "{hao} Hào");
    map.put("currency.compact_xu", "{amount} Xu");

    // Lỗi lệnh
    map.put("cmd.error.invalid_number", "Số tiền '{input}' không hợp lệ! Hãy nhập số (Ví dụ: 10 hoặc 1.5).");
    map.put("cmd.error.nan_or_inf", "Giá trị tiền tệ không hợp lệ!");
    map.put("cmd.error.min_amount", "Số tiền tối thiểu phải là {min} Xu!");
    map.put("cmd.error.self_pay", "Bạn không thể tự chuyển tiền cho chính mình!");
    map.put("cmd.error.not_enough_money", "Bạn không có đủ số dư để thực hiện giao dịch này!");

    // /bal
    map.put("cmd.bal.self", "Số dư của bạn: ");
    map.put("cmd.bal.other", "Số dư của {player}: ");

    // /pay
    map.put("cmd.pay.sent", "Đã chuyển {money} cho {player}");
    map.put("cmd.pay.received", "Bạn đã nhận được {money} từ {player}");

    // /eco (Admin)
    map.put("cmd.eco.reload", "✔ Đã tải lại thành công Cấu hình, Giá Shop và Gói Ngôn Ngữ KyoEconomy!");
    map.put("cmd.eco.add", "Đã cộng {money} cho {player}");
    map.put("cmd.eco.remove", "Đã trừ {money} của {player}");
    map.put("cmd.eco.set", "Đã đặt số dư của {player} thành {money}");

    // Thông báo Chợ Đen
    map.put("cmd.ah.error.max_listings", "Bạn đã treo tối đa {max} vật phẩm trên Chợ Đen! Hãy chờ bán bớt hoặc thu hồi đồ cũ.");
    map.put("cmd.ah.sell.success", "Đã treo [{item}] lên Chợ Đen với giá {money} (Đang treo: {used}/{max} ô)!");
    map.put("cmd.ah.sell.broadcast.prefix", "[Chợ Đen] ");
    map.put("cmd.ah.sell.broadcast.body", "{player} vừa treo bán [{item}] giá {money}! Gõ /{cmd} để vào xem ngay.");

    // Lệnh /eco help
    map.put("cmd.help.header", "=== DANH SÁCH LỆNH KYO ECONOMY ===");
    map.put("cmd.help.bal", "• /{cmd} [người_chơi] : Xem số dư của bạn hoặc người khác.");
    map.put("cmd.help.pay", "• /{cmd} <người_chơi> <số_xu> : Chuyển tiền cho người chơi khác.");
    map.put("cmd.help.shop", "• /{cmd} : Mở Cửa Hàng Máy Chủ.");
    map.put("cmd.help.ah", "• /{cmd} [mail] : Mở Chợ Đen Người Chơi (Mua, Treo Bán & Hòm Thư).");
    map.put("cmd.help.admin", "• /{cmd} <config | add | remove | set | reload> : Lệnh Quản Trị.");

    // Thông báo Shop & Bảng Xếp Hạng
    map.put("shop.broadcast.prefix", "[Cửa Hàng] ");
    map.put("shop.broadcast.price_fluctuation", "Thị trường vừa biến động! Giá cả vật phẩm đã được cập nhật mới.");
    map.put("shop.broadcast.market_rumor.1", "Nghe đồn giới thương buôn đang ráo riết săn lùng {top_up}, trong khi {top_down} lại đang chất đống ngoài sạp...");
    map.put("shop.broadcast.market_rumor.2", "Lời đồn trong chợ tối nay cho hay {top_up} bỗng trở nên khan hiếm, còn {top_down} thì đang rớt giá...");
    map.put("shop.broadcast.market_rumor.3", "Các đoàn buôn kháo nhau rằng {top_up} đang được giới nhà giàu hỏi mua, trái ngược với cảnh đìu hiu của {top_down}...");
    map.put("shop.broadcast.market_rumor_single", "Giang hồ đồn rằng giá cả của {item} ngoài Cửa Hàng vừa có biến động đáng kể...");
    map.put("leaderboard.rank.1", "✦ 👑 [ĐẠI PHÚ HỘ] ✦ ");
    map.put("leaderboard.rank.2", "✧ 🌟 [CỰ PHÚ] ✧ ");
    map.put("leaderboard.rank.3", "🔸 💎 [ĐẠI THƯƠNG] 🔸 ");
    map.put("leaderboard.rank.4", "🔹 ⚜ [TÀI PHIỆT] 🔹 ");
    map.put("leaderboard.rank.5", "▪ 🪙 [PHÚ HÀO] ▪ ");

    // Dùng chung GUI
    map.put("gui.common.prev_page", "Trang Trước");
    map.put("gui.common.next_page", "Trang Sau");
    map.put("gui.common.page_info", "Trang {page} / {total}");

    // Giao diện Shop Người Chơi - Danh mục (6 Tab chuẩn)
    map.put("gui.shop.menu.title", "Danh Mục Cửa Hàng Máy Chủ");
    map.put("gui.shop.menu.blocks.name", "🧱 Khối Xây Dựng & Cảnh Quan");
    map.put("gui.shop.menu.blocks.lore", "Chuyên mục: Các loại gỗ, đá, đất, cát...");
    map.put("gui.shop.menu.food.name", "🍎 Nông Sản & Thức Ăn");
    map.put("gui.shop.menu.food.lore", "Chuyên mục: Lúa mì, thịt, rau củ, hạt giống...");
    map.put("gui.shop.menu.materials.name", "⚙️ Nguyên Liệu Chế Tạo");
    map.put("gui.shop.menu.materials.lore", "Chuyên mục: Đá lửa, phôi quặng, nguyên liệu gốc...");
    map.put("gui.shop.menu.equipment.name", "🛡️ Trang Bị & Vũ Khí");
    map.put("gui.shop.menu.equipment.lore", "Chuyên mục: Áo giáp, kiếm, công cụ lao động...");
    map.put("gui.shop.menu.mob_drops.name", "💀 Chiến Lợi Phẩm Quái Vật");
    map.put("gui.shop.menu.mob_drops.lore", "Chuyên mục: Thịt thối, xương, thuốc súng, ngọc ender...");
    map.put("gui.shop.menu.special.name", "🌟 Đồ Đặc Biệt & Hiếm");
    map.put("gui.shop.menu.special.lore", "Chuyên mục: Trái tim biển cả, sách phù phép...");

    // Giao diện Shop Người Chơi - Trang chi tiết
    map.put("gui.shop.page.title_prefix", "Cửa Hàng ➔ ");
    map.put("gui.shop.cat.blocks", "Khối Xây Dựng");
    map.put("gui.shop.cat.food", "Nông Sản & Thực Phẩm");
    map.put("gui.shop.cat.materials", "Nguyên Liệu Chế Tạo");
    map.put("gui.shop.cat.equipment", "Trang Bị & Vũ Khí");
    map.put("gui.shop.cat.mob_drops", "Chiến Lợi Phẩm Quái Vật");
    map.put("gui.shop.cat.special", "Đồ Đặc Biệt & Hiếm");
    map.put("gui.shop.item.buy_price", "Giá mua: ");
    map.put("gui.shop.item.sell_price", "Giá bán cơ bản: ");
    map.put("gui.shop.item.shop_interact_header", "🛒 Tương tác trên Shop (Khung trên):");
    map.put("gui.shop.item.shop_interact_hint", "   Chuột Trái: Mua 1 | Shift+Trái: Mua Stack | Chuột Phải: Bán 1 | Shift+Phải: Bán hết");
    map.put("gui.shop.item.inv_interact_header", "⚡ Mẹo tương tác đồ trong Túi của bạn (Khung dưới):");
    map.put("gui.shop.item.inv_interact_hint", "   Chuột Phải: Thẩm định giá | Shift+Phải: BÁN ĐỨT");
    map.put("gui.shop.btn.back.name", "🔙 Quay Lại Danh Mục");
    map.put("gui.shop.btn.back.lore", "Bấm để quay về Sảnh chọn loại cửa hàng.");

    // Giao diện Shop Người Chơi - Thông báo & Thẩm định
    map.put("gui.shop.msg.drag_sold", "Đã thu mua {count}x {item} từ con trỏ, cộng thêm {money}!");
    map.put("gui.shop.msg.not_accepted", "Vật phẩm này không được thu mua tại Cửa Hàng Máy Chủ!");
    map.put("gui.shop.msg.custom_item_blocked", "Cửa hàng chặn thu mua đồ đổi tên, đồ có Lore, đồ custom hoặc hộp/túi đang chứa đồ để tránh bán nhầm!");
    map.put("gui.shop.msg.custom_item_skipped", "Đã bảo vệ và giữ lại {count} ô đồ custom/đổi tên/có chứa đồ trong túi của bạn.");
    map.put("gui.shop.msg.item_unavailable", "Vật phẩm này hiện không còn bán trong Cửa Hàng Máy Chủ!");
    map.put("gui.shop.msg.price_changed", "Giá Cửa Hàng vừa biến động ({old} -> {new})! Đã hủy giao dịch để bảo vệ bạn.");
    map.put("gui.shop.msg.buy_inventory_full", "Túi đồ của bạn không đủ chỗ trống để mua số lượng này!");
    map.put("gui.shop.msg.balance_full", "Số dư của bạn sắp chạm giới hạn tối đa! Đã hủy bán để bảo vệ vật phẩm.");
    map.put("gui.shop.msg.inv_sold", "Đã bán đứt {count}x {item}, thu về {money}!");
    map.put("gui.shop.appraise.header", "------- 🔍 KẾT QUẢ THẨM ĐỊNH GIÁ CƠ BẢN -------");
    map.put("gui.shop.appraise.item", "Vật phẩm: {item}");
    map.put("gui.shop.appraise.base", "• Giá trị phế liệu gốc (1x): {money}");
    map.put("gui.shop.appraise.durability", "• Độ bền còn lại: {percent}%");
    map.put("gui.shop.appraise.durability_low", "• Độ bền còn lại: {percent}% (Dưới 20% không tính thưởng phù phép)");
    map.put("gui.shop.appraise.enchant", "• Giá trị phù phép tích hợp (1x): {money}");
    map.put("gui.shop.appraise.total", "➡ Tổng thu mua dự kiến cho MỘT món: {money}");
    map.put("gui.shop.appraise.custom_warning", "⚠ Lưu ý: Đồ custom, đổi tên, có Lore hoặc hộp/túi chứa đồ đều bị chặn bán!");
    map.put("gui.shop.appraise.footer", "--------------------------------------------");
    map.put("gui.shop.msg.sell_one_success", "Đã bán thành công 1x {item}, thu về {money}!");
    map.put("gui.shop.msg.sell_not_found", "Bạn không có vật phẩm này trong hành trang để bán!");
    map.put("gui.shop.msg.sell_all_success", "Đã xả kho thành công {count}x {item}, thu về {money}!");
    map.put("gui.shop.msg.sell_all_not_found", "Bạn không có vật phẩm này trong hành trang để xả kho!");
    map.put("gui.shop.msg.buy_success", "Đã mua thành công {count}x {item} với giá {money}!");
    map.put("gui.shop.msg.buy_not_enough", "Bạn không có đủ {money} để mua vật phẩm này!");

    // Giao diện Quản Trị Shop (/eco config)
    map.put("admin.shop.title", "Quản Trị Shop ({mode}) [{page}/{total}]");
    map.put("admin.shop.mode.edit_price", "Chỉnh Giá / Min");
    map.put("admin.shop.mode.edit_dynamic", "Chỉnh Max / Dao Động");
    map.put("admin.shop.mode.edit_category", "Đổi Danh Mục");
    map.put("admin.shop.mode.delete", "Xóa Nhanh");
    map.put("admin.shop.filter.all", "Tất Cả Danh Mục");
    map.put("admin.shop.item.id", "Mã ID: {id}");
    map.put("admin.shop.item.category", "Danh mục: {category}");
    map.put("admin.shop.item.type_fixed", "Loại giá: Giá Cố Định");
    map.put("admin.shop.item.type_dynamic", "Loại giá: Dao Động Thị Trường");
    map.put("admin.shop.item.fixed_price", "Giá niêm yết: {price}");
    map.put("admin.shop.item.dynamic_range", "Biên độ: {min} - {max} (Hiện tại: {current})");
    map.put("admin.shop.item.sell_value", "Giá thu mua (10%): {sell}");
    map.put("admin.shop.item.hint_price", "Chuột Trái: +{step} | Chuột Phải: -{step} | Shift: ±10x");
    map.put("admin.shop.item.hint_dynamic", "Chuột Trái: +Max ({step}) | Chuột Phải: -Max (≤Min = Cố Định)");
    map.put("admin.shop.item.hint_category", "Chuột Trái: Danh mục sau | Chuột Phải: Danh mục trước");
    map.put("admin.shop.item.hint_delete", "Bấm để GỠ KHỎI shop.json ngay lập tức!");
    map.put("admin.shop.btn.filter", "Bộ Lọc: {filter}");
    map.put("admin.shop.btn.filter_lore", "Chuột Trái: Đổi Tab | Chuột Phải: Xem Tất Cả (Kiêm nhóm Kéo-Thả)");
    map.put("admin.shop.btn.step", "Bước Nhảy: {step}");
    map.put("admin.shop.btn.step_lore", "Bấm để đổi mức chỉnh (0.01 / 0.1 / 1 / 10 / 100 / 1k / 10k Xu)");
    map.put("admin.shop.btn.sort", "Sắp Xếp Thông Minh");
    map.put("admin.shop.btn.sort_lore", "Bấm để xếp gọn toàn bộ shop theo Bộ Chất Liệu & Bậc Giá");
    map.put("admin.shop.btn.mode", "Chế Độ: {mode}");
    map.put("admin.shop.btn.mode_lore", "Bấm chuyển: Giá Gốc / Giá Max / Danh Mục / Xóa Nhanh");
    map.put("admin.shop.btn.guide_line1", "• Kéo & Thả Chuột Trái vào rương trên: Thêm Giá Dao Động (Tự định giá)");
    map.put("admin.shop.btn.guide_line2", "• Kéo & Thả Chuột Phải vào rương trên: Thêm Giá Cố Định");
    map.put("admin.shop.btn.guide_line3", "• Bấm trong túi đồ dưới hoàn toàn an toàn để sắp xếp");
    map.put("admin.shop.btn.roll", "Quay Biến Động Giá Ngay");
    map.put("admin.shop.btn.roll_lore", "Bấm để làm mới ngẫu nhiên toàn bộ mặt hàng dao động");
    map.put("admin.shop.btn.reload", "Hot-Reload Cấu Hình & Ngôn Ngữ");
    map.put("admin.shop.btn.reload_lore", "Nạp lại commands.json, shop.json và thư mục lang/");
    map.put("admin.shop.msg.added_fixed", "[Quản Trị Shop] Đã thêm {item} với giá cố định {price} vào mục [{category}]!");
    map.put("admin.shop.msg.added_dynamic", "[Quản Trị Shop] Đã thêm {item} giá dao động ({min} - {max}) vào mục [{category}]!");
    map.put("admin.shop.msg.removed", "[Quản Trị Shop] Đã xóa {item} khỏi shop.json!");
    map.put("admin.shop.msg.sorted", "[Quản Trị Shop] Đã sắp xếp lại toàn bộ cửa hàng theo bộ vật liệu và bậc giá!");
    map.put("admin.shop.msg.rolled", "[Quản Trị Shop] Đã quay biến động giá mới cho toàn bộ cửa hàng!");
    map.put("admin.shop.msg.reloaded", "[Quản Trị Shop] Đã tải lại toàn bộ cấu hình và gói ngôn ngữ!");
    map.put("admin.shop.msg.save_failed", "[Quản Trị Shop] Không thể lưu shop.json! Kiểm tra log trên console máy chủ.");

    // Giao diện Chợ Đen (/ah)
    map.put("gui.ah.hub.title", "Chợ Đen Người Chơi");
    map.put("gui.ah.hub.buy.name", "🛒 Khu Mua Sắm (Mua Đồ)");
    map.put("gui.ah.hub.buy.lore1", "Xem và mua các vật phẩm do người chơi khác rao bán.");
    map.put("gui.ah.hub.buy.lore2", "Hiện đang bày bán: {count} món");
    map.put("gui.ah.hub.sell.name", "💰 Gian Hàng Của Tôi (Treo Bán & Chỉnh Giá)");
    map.put("gui.ah.hub.sell.lore1", "Thả trực tiếp đồ vào gian hàng và tự do chỉnh sửa giá bán.");
    map.put("gui.ah.hub.sell.lore2", "Số ô đang treo: {used}/{max}");
    map.put("gui.ah.hub.mail.name", "📦 Hòm Thư Hoàn Trả ({count})");
    map.put("gui.ah.hub.mail.lore1", "Nhận lại vật phẩm chưa bán hết sau 7 ngày.");
    map.put("gui.ah.btn.back_hub", "🔙 Quay Lại Sảnh Chợ Đen");
    map.put("gui.ah.buy.title", "Chợ Đen ➔ Khu Mua Sắm");
    map.put("gui.ah.sell.title", "Gian Hàng Của Tôi ({used}/{max} Ô)");
    map.put("gui.ah.sell.mode_price", "Chỉnh Giá Bán");
    map.put("gui.ah.sell.mode_reclaim", "Thu Hồi Nhanh");
    map.put("gui.ah.sell.btn_step", "Bước Nhảy Giá: {step}");
    map.put("gui.ah.sell.btn_step_lore1", "Là giá khởi điểm khi thả đồ mới & mức tăng/giảm mỗi lần bấm.");
    map.put("gui.ah.sell.btn_step_lore2", "Bấm để đổi mức (0.01 / 0.1 / 1 / 10 / 100 / 1k / 10k Xu)");
    map.put("gui.ah.sell.btn_mode", "Chế Độ Bấm: {mode}");
    map.put("gui.ah.sell.btn_mode_lore", "Bấm để chuyển giữa Chỉnh Giá Bán & Thu Hồi Nhanh");
    map.put("gui.ah.sell.hint_price", "Chuột Trái: +{step} | Chuột Phải: -{step} | Shift: ±10x");
    map.put("gui.ah.sell.hint_quick_reclaim", "Chuột Giữa / Phím Q: Thu hồi ngay");
    map.put("gui.ah.sell.draft_exists", "Bạn đang có một vật phẩm nháp chờ đăng! Hãy xác nhận hoặc hủy trước khi thêm món khác.");
    map.put("gui.ah.sell.draft_staged", "Đã đưa {item} vào nháp với giá {money}. Hãy chỉnh giá rồi bấm Xác Nhận để đăng bán!");
    map.put("gui.ah.sell.draft_header", "● BẢN NHÁP (Chưa đăng bán)");
    map.put("gui.ah.sell.draft_hint_price", "Chuột Trái: +{step} | Chuột Phải: -{step} (Shift x10)");
    map.put("gui.ah.sell.draft_empty_name", "Ô Đăng Nháp (Trống)");
    map.put("gui.ah.sell.draft_empty_lore", "Kéo thả đồ vào khung trên hoặc Shift+Click trong túi để đưa vào nháp an toàn.");
    map.put("gui.ah.sell.btn_confirm", "✔ XÁC NHẬN ĐĂNG BÁN");
    map.put("gui.ah.sell.btn_confirm_lore1", "Giá niêm yết: {money}");
    map.put("gui.ah.sell.btn_confirm_lore2", "Thời hạn: 7 ngày | Thuế sàn: 5% khi bán thành công.");
    map.put("gui.ah.sell.btn_cancel", "✖ HỦY BẢN NHÁP");
    map.put("gui.ah.sell.btn_cancel_lore", "Hủy bản nháp (vật phẩm vẫn nằm nguyên an toàn trong túi đồ).");
    map.put("gui.ah.sell.draft_returned", "Đã hủy nháp {item} (vật phẩm vẫn an toàn trong túi đồ).");
    map.put("gui.ah.sell.draft_missing", "Không tìm thấy đúng vật phẩm {item} trong túi đồ! Đã hủy bản nháp.");
    map.put("gui.ah.sell.draft_no_space", "Túi đồ không đủ chỗ trống để cất lại vật phẩm trên tay khi tạo nháp.");
    map.put("gui.ah.sell.guide_title", "Hướng Dẫn Treo Đồ & Chỉnh Giá");
    map.put("gui.ah.sell.guide_line1", "• Kéo & Thả vật phẩm vào khung trên để tạo nháp giá {step}");
    map.put("gui.ah.sell.guide_line2", "• Hoặc Shift + Bấm đồ dưới túi để đưa vào nháp giá {step}");
    map.put("gui.ah.sell.guide_line3", "• Chỉnh giá ở ô Bản Nháp rồi bấm Xác Nhận mới đăng bán");
    map.put("gui.ah.lore.seller", "Người bán: {player}");
    map.put("gui.ah.lore.price", "Giá: {money}");
    map.put("gui.ah.lore.expires", "Hết hạn sau: {time}");
    map.put("gui.ah.time_left_days", "{days}n {hours}g");
    map.put("gui.ah.time_left", "{hours}g {minutes}p");
    map.put("gui.ah.lore.own_item", "Bấm để thu hồi vật phẩm này");
    map.put("gui.ah.lore.click_buy", "Chuột Trái: Mua vật phẩm");
    map.put("gui.ah.filter.all", "Tất Cả Danh Mục");
    map.put("gui.ah.filter.equipment", "Trang Bị & Vũ Khí");
    map.put("gui.ah.filter.blocks", "Khối Xây Dựng");
    map.put("gui.ah.filter.food", "Nông Sản & Thức Ăn");
    map.put("gui.ah.filter.materials", "Nguyên Liệu & Quái Rớt");
    map.put("gui.ah.filter.special", "Đồ Hiếm & Khác");
    map.put("gui.ah.sort.newest", "Mới Treo Nhất");
    map.put("gui.ah.sort.price_asc", "Giá: Thấp ➔ Cao");
    map.put("gui.ah.sort.price_desc", "Giá: Cao ➔ Thấp");
    map.put("gui.ah.sort.expiring", "Sắp Hết Hạn");
    map.put("gui.ah.btn.filter", "Bộ Lọc: {filter}");
    map.put("gui.ah.btn.filter_lore", "Chuột Trái: Đổi danh mục | Chuột Phải: Xem tất cả");
    map.put("gui.ah.btn.sort", "Sắp Xếp: {sort}");
    map.put("gui.ah.btn.sort_lore", "Bấm để đổi thứ tự hiển thị");
    map.put("gui.ah.btn.mailbox", "Hòm Thư Nhận Đồ ({count})");
    map.put("gui.ah.btn.mailbox_lore", "Bấm để nhận lại vật phẩm hoàn trả sau 7 ngày");
    map.put("gui.ah.btn.mailbox_warn", "⚠ Chỉ lưu tối đa 7 ngày, quá hạn sẽ mất trắng!");
    map.put("gui.ah.mail.title", "Hòm Thư Hoàn Trả Chợ Đen ({count})");
    map.put("gui.ah.mail.expired_note", "Trạng thái: Hết hạn ký gửi (quá 7 ngày)");
    map.put("gui.ah.mail.vanish_in", "Tự hủy vĩnh viễn sau: {time}");
    map.put("gui.ah.mail.click_claim", "Chuột Trái: Nhận lại vào hành trang");
    map.put("gui.ah.mail.warning_title", "⚠ Lưu Ý Lưu Trữ Hòm Thư");
    map.put("gui.ah.mail.warning_line1", "Vật phẩm chỉ được giữ tối đa 7 ngày.");
    map.put("gui.ah.mail.warning_line2", "Không nhận đúng hạn sẽ bị mất trắng!");
    map.put("gui.ah.mail.btn_claim_all", "Nhận Tất Cả ({count} món)");
    map.put("gui.ah.mail.claimed_one", "Đã nhận lại {item} từ Hòm Thư Chợ Đen!");
    map.put("gui.ah.mail.claimed_all", "Đã nhận toàn bộ {count} vật phẩm hết hạn từ Hòm Thư!");
    map.put("gui.ah.mail.claimed_all_partial", "Đã nhận {claimed} món. Còn {skipped} món được giữ an toàn trong Hòm Thư vì túi đồ đầy!");
    map.put("gui.ah.mail.inventory_full", "Túi đồ không đủ chỗ trống! Vật phẩm vẫn được giữ an toàn trong Hòm Thư.");
    map.put("gui.ah.mail.login_notify", "Bạn có {count} vật phẩm đang chờ nhận trong Hòm Thư Chợ Đen (món sớm nhất tự hủy sau {time})! Gõ /{cmd} mail để nhận lại.");
    map.put("gui.ah.offline_sales.notify", "Trong lúc bạn offline, đã bán được {count} món trên Chợ Đen và thu về {money} (đã trừ thuế 5%)!");
    map.put("gui.ah.mail.permanently_lost", "Vật phẩm [{item}] trong Hòm Thư Chợ Đen đã quá hạn 7 ngày không nhận và bị tiêu hủy vĩnh viễn!");
    map.put("gui.ah.msg.expired_to_mail", "Vật phẩm [{item}] treo trên Chợ Đen đã hết hạn 7 ngày và chuyển vào Hòm Thư! Hãy gõ /{cmd} mail nhận lại trong 7 ngày trước khi mất trắng.");
    map.put("gui.ah.broadcast.prefix", "[Chợ Đen] ");
    map.put("gui.ah.buy.already_sold", "Vật phẩm này đã bị người khác mua hoặc gỡ xuống!");
    map.put("gui.ah.buy.price_changed", "Giá vật phẩm vừa thay đổi ({old} -> {new})! Đã hủy giao dịch để bảo vệ bạn.");
    map.put("gui.ah.buy.inventory_full", "Túi đồ của bạn không đủ chỗ trống để nhận vật phẩm này!");
    map.put("gui.ah.buy.seller_balance_full", "Ví người bán đã chạm giới hạn tối đa! Đã hủy giao dịch an toàn.");
    map.put("gui.ah.buy.success_buyer", "Bạn đã mua thành công {item} với giá {money}!");
    map.put("gui.ah.buy.success_seller", "Hàng {item} của bạn đã được bán! Giá: {money} (Bị trừ 5% thuế, thực nhận: {net_money})");
    map.put("gui.ah.buy.not_enough", "Bạn không có đủ {money} để mua vật phẩm này!");
    map.put("gui.ah.reclaim.inventory_full", "Túi đồ của bạn không đủ chỗ trống để thu hồi vật phẩm này!");
    map.put("gui.ah.reclaim.success", "Đã thu hồi vật phẩm treo bán {item} thành công!");

    return map;
  }
}