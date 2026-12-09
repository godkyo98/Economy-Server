package kyoeconomy.command;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.context.CommandContext;
import kyoeconomy.config.KyoEconomyConfig;
import kyoeconomy.config.ShopConfigManager;
import kyoeconomy.data.KyoEconomyState;
import kyoeconomy.data.KyoMarketState;
import kyoeconomy.data.MarketItem;
import kyoeconomy.gui.KyoMarketGui;
import kyoeconomy.gui.KyoShopGui;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandPermissionLevels; // Nếu báo đỏ, nhấn Alt + Enter để IntelliJ tự trỏ đúng package 26.4
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.commands.arguments.StringArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

import java.util.Collection;
import java.util.UUID;

public class KyoEconomyCommands {

  public static void register() {
    CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) -> {
      registerBal(dispatcher);
      registerPay(dispatcher);
      registerAdmin(dispatcher);
      registerShop(dispatcher);
      registerAh(dispatcher);
    });
  }

  // Hàm tiện ích hỗ trợ định dạng tiền tệ đẹp mắt trong khung Chat cho người chơi
  private static String formatMoney(long totalHao) {
    long xu = totalHao / 1000;
    long hao = totalHao % 1000;
    if (xu > 0 && hao > 0) return String.format("%,d Xu %,d Hào", xu, hao);
    if (xu > 0) return String.format("%,d Xu", xu);
    return String.format("%,d Hào", hao);
  }

  // Hàm kiểm tra và chuyển đổi chuỗi số thập phân sang Xu (trả về -1 nếu không hợp lệ)
  private static double parseXuAmount(CommandContext<CommandSourceStack> context, String argName, double minXu) {
    String raw = StringArgument.getString(context, argName);
    try {
      double value = Double.parseDouble(raw);
      if (Double.isNaN(value) || Double.isInfinite(value)) {
        context.getSource().sendSystemMessage(Component.literal("Số tiền không hợp lệ!").withStyle(ChatFormatting.RED));
        return -1;
      }
      if (value < minXu) {
        context.getSource().sendSystemMessage(Component.literal("Số tiền tối thiểu phải là " + minXu + " Xu!").withStyle(ChatFormatting.RED));
        return -1;
      }
      return value;
    } catch (NumberFormatException e) {
      context.getSource().sendSystemMessage(Component.literal("Số tiền '" + raw + "' không hợp lệ! Hãy nhập số (Ví dụ: 10 hoặc 1.5).").withStyle(ChatFormatting.RED));
      return -1;
    }
  }

  // 1. LỆNH XEM TIỀN (/bal)
  private static void registerBal(CommandDispatcher<CommandSourceStack> dispatcher) {
    for (String alias : KyoEconomyConfig.CMD_BAL) {
      dispatcher.register(Commands.literal(alias)
              .executes(context -> {
                ServerPlayer player = context.getSource().getPlayerOrException();
                KyoEconomyState state = KyoEconomyState.getServerState(context.getSource().getServer());
                long totalHao = state.getBalance(player.getUUID());

                player.sendSystemMessage(Component.literal("Số dư của bạn: ").withStyle(ChatFormatting.GRAY)
                        .append(Component.literal(formatMoney(totalHao)).withStyle(ChatFormatting.GOLD)));
                return 1;
              })
              .then(Commands.argument("target", EntityArgument.player())
                      .executes(context -> {
                        ServerPlayer adminOrPlayer = context.getSource().getPlayerOrException();
                        ServerPlayer target = EntityArgument.getPlayer(context, "target");
                        KyoEconomyState state = KyoEconomyState.getServerState(context.getSource().getServer());
                        long totalHao = state.getBalance(target.getUUID());

                        adminOrPlayer.sendSystemMessage(Component.literal("Số dư của " + target.getScoreboardName() + ": ").withStyle(ChatFormatting.GRAY)
                                .append(Component.literal(formatMoney(totalHao)).withStyle(ChatFormatting.GOLD)));
                        return 1;
                      })
              )
      );
    }
  }

  // 2. LỆNH CHUYỂN TIỀN (/pay <player> <số_xu_thập_phân>)
  private static void registerPay(CommandDispatcher<CommandSourceStack> dispatcher) {
    for (String alias : KyoEconomyConfig.CMD_PAY) {
      dispatcher.register(Commands.literal(alias)
              .then(Commands.argument("player", EntityArgument.player())
                      .then(Commands.argument("amount", StringArgument.word())
                              .executes(context -> {
                                ServerPlayer source = context.getSource().getPlayerOrException();
                                ServerPlayer target = EntityArgument.getPlayer(context, "player");

                                double amountInXu = parseXuAmount(context, "amount", 0.001);
                                if (amountInXu < 0) return 0;

                                long amountInHao = Math.round(amountInXu * 1000);

                                if (source.getUUID().equals(target.getUUID())) {
                                  source.sendSystemMessage(Component.literal("Bạn không thể tự chuyển tiền cho chính mình!").withStyle(ChatFormatting.RED));
                                  return 0;
                                }

                                KyoEconomyState state = KyoEconomyState.getServerState(context.getSource().getServer());
                                if (state.getBalance(source.getUUID()) >= amountInHao) {
                                  state.removeBalance(source.getUUID(), amountInHao);
                                  state.addBalance(target.getUUID(), amountInHao);

                                  source.sendSystemMessage(Component.literal("Đã chuyển " + formatMoney(amountInHao) + " cho " + target.getScoreboardName()).withStyle(ChatFormatting.GREEN));
                                  target.sendSystemMessage(Component.literal("Bạn đã nhận được " + formatMoney(amountInHao) + " từ " + source.getScoreboardName()).withStyle(ChatFormatting.GREEN));
                                  return 1;
                                } else {
                                  source.sendSystemMessage(Component.literal("Bạn không có đủ số dư để thực hiện giao dịch này!").withStyle(ChatFormatting.RED));
                                  return 0;
                                }
                              })
                      )
              )
      );
    }
  }

  // 3. LỆNH ADMIN QUẢN LÝ TIỀN (/eco) - Chuẩn phân quyền Minecraft 26.4
  private static void registerAdmin(CommandDispatcher<CommandSourceStack> dispatcher) {
    for (String alias : KyoEconomyConfig.CMD_ECO) {
      dispatcher.register(Commands.literal(alias)
              .requires(Commands.hasPermission(CommandPermissionLevels.LEVEL_GAMEMASTERS))
              .then(Commands.literal("reload")
                      .executes(context -> {
                        KyoEconomyConfig.loadConfig();
                        ShopConfigManager.loadShop();
                        context.getSource().sendSystemMessage(Component.literal("✔ Đã tải lại thành công Cấu hình và Giá Shop KyoEconomy!").withStyle(ChatFormatting.GREEN));
                        return 1;
                      })
              )
              .then(Commands.literal("add")
                      .then(Commands.argument("players", EntityArgument.players())
                              .then(Commands.argument("amount", StringArgument.word())
                                      .executes(context -> {
                                        double amountInXu = parseXuAmount(context, "amount", 0.001);
                                        if (amountInXu < 0) return 0;

                                        Collection<ServerPlayer> targets = EntityArgument.getPlayers(context, "players");
                                        long amountInHao = Math.round(amountInXu * 1000);

                                        KyoEconomyState state = KyoEconomyState.getServerState(context.getSource().getServer());
                                        for (ServerPlayer target : targets) {
                                          state.addBalance(target.getUUID(), amountInHao);
                                          context.getSource().sendSystemMessage(Component.literal("Đã cộng " + formatMoney(amountInHao) + " cho " + target.getScoreboardName()).withStyle(ChatFormatting.GREEN));
                                        }
                                        return targets.size();
                                      })
                              )
                      )
              )
              .then(Commands.literal("remove")
                      .then(Commands.argument("players", EntityArgument.players())
                              .then(Commands.argument("amount", StringArgument.word())
                                      .executes(context -> {
                                        double amountInXu = parseXuAmount(context, "amount", 0.001);
                                        if (amountInXu < 0) return 0;

                                        Collection<ServerPlayer> targets = EntityArgument.getPlayers(context, "players");
                                        long amountInHao = Math.round(amountInXu * 1000);

                                        KyoEconomyState state = KyoEconomyState.getServerState(context.getSource().getServer());
                                        for (ServerPlayer target : targets) {
                                          state.removeBalance(target.getUUID(), amountInHao);
                                          context.getSource().sendSystemMessage(Component.literal("Đã trừ " + formatMoney(amountInHao) + " của " + target.getScoreboardName()).withStyle(ChatFormatting.RED));
                                        }
                                        return targets.size();
                                      })
                              )
                      )
              )
              .then(Commands.literal("set")
                      .then(Commands.argument("players", EntityArgument.players())
                              .then(Commands.argument("amount", StringArgument.word())
                                      .executes(context -> {
                                        double amountInXu = parseXuAmount(context, "amount", 0.0);
                                        if (amountInXu < 0) return 0;

                                        Collection<ServerPlayer> targets = EntityArgument.getPlayers(context, "players");
                                        long amountInHao = Math.round(amountInXu * 1000);

                                        KyoEconomyState state = KyoEconomyState.getServerState(context.getSource().getServer());
                                        for (ServerPlayer target : targets) {
                                          state.setBalance(target.getUUID(), amountInHao);
                                          context.getSource().sendSystemMessage(Component.literal("Đã đặt số dư của " + target.getScoreboardName() + " thành " + formatMoney(amountInHao)).withStyle(ChatFormatting.GREEN));
                                        }
                                        return targets.size();
                                      })
                              )
                      )
              )
      );
    }
  }

  // 4. LỆNH SHOP
  private static void registerShop(CommandDispatcher<CommandSourceStack> dispatcher) {
    for (String alias : KyoEconomyConfig.CMD_SHOP) {
      dispatcher.register(Commands.literal(alias)
              .executes(context -> {
                ServerPlayer player = context.getSource().getPlayerOrException();
                KyoShopGui gui = new KyoShopGui(player);
                gui.open();
                return 1;
              })
              .then(Commands.literal("additem")
                      .requires(Commands.hasPermission(CommandPermissionLevels.LEVEL_GAMEMASTERS))
                      .then(Commands.argument("price", StringArgument.word())
                              .executes(context -> {
                                ServerPlayer admin = context.getSource().getPlayerOrException();
                                ItemStack itemInHand = admin.getMainHandItem();

                                if (itemInHand.isEmpty()) {
                                  admin.sendSystemMessage(Component.literal("Bạn phải cầm một vật phẩm trên tay để thêm vào Shop!").withStyle(ChatFormatting.RED));
                                  return 0;
                                }

                                double priceXu = parseXuAmount(context, "price", 0.01);
                                if (priceXu < 0) return 0;

                                String itemName = itemInHand.getHoverName().getString();
                                boolean success = ShopConfigManager.addAndSaveItem(itemInHand.getItem(), itemName, 0, 0, priceXu, -1);

                                if (success) {
                                  admin.sendSystemMessage(Component.literal("Đã thêm [" + itemName + "] vào Shop với giá " + priceXu + " Xu!").withStyle(ChatFormatting.GREEN));
                                } else {
                                  admin.sendSystemMessage(Component.literal("Lỗi khi ghi vào file shop.json!").withStyle(ChatFormatting.RED));
                                }
                                return 1;
                              })
                      )
              )
              .then(Commands.literal("adddynamic")
                      .requires(Commands.hasPermission(CommandPermissionLevels.LEVEL_GAMEMASTERS))
                      .then(Commands.argument("minPrice", StringArgument.word())
                              .then(Commands.argument("maxPrice", StringArgument.word())
                                      .executes(context -> {
                                        ServerPlayer admin = context.getSource().getPlayerOrException();
                                        ItemStack itemInHand = admin.getMainHandItem();

                                        if (itemInHand.isEmpty()) {
                                          admin.sendSystemMessage(Component.literal("Bạn phải cầm một vật phẩm trên tay để thêm vào Shop!").withStyle(ChatFormatting.RED));
                                          return 0;
                                        }

                                        double minXu = parseXuAmount(context, "minPrice", 0.001);
                                        if (minXu < 0) return 0;

                                        double maxXu = parseXuAmount(context, "maxPrice", 0.001);
                                        if (maxXu < 0) return 0;

                                        if (minXu > maxXu) {
                                          admin.sendSystemMessage(Component.literal("Giá Min không thể lớn hơn giá Max!").withStyle(ChatFormatting.RED));
                                          return 0;
                                        }

                                        String itemName = itemInHand.getHoverName().getString();
                                        boolean success = ShopConfigManager.addAndSaveItem(itemInHand.getItem(), itemName, minXu, maxXu, 0, -1);

                                        if (success) {
                                          admin.sendSystemMessage(Component.literal("Đã thêm [" + itemName + "] vào Shop (Giá dao động: " + minXu + " - " + maxXu + " Xu)!").withStyle(ChatFormatting.GREEN));
                                        } else {
                                          admin.sendSystemMessage(Component.literal("Lỗi khi ghi vào file shop.json!").withStyle(ChatFormatting.RED));
                                        }
                                        return 1;
                                      })
                              )
                      )
              )
      );
    }
  }

  // 5. LỆNH MỞ CHỢ ĐEN NGƯỜI CHƠI (/ah)
  private static void registerAh(CommandDispatcher<CommandSourceStack> dispatcher) {
    for (String alias : KyoEconomyConfig.CMD_AH) {
      dispatcher.register(Commands.literal(alias)
              .executes(context -> {
                ServerPlayer player = context.getSource().getPlayerOrException();
                new KyoMarketGui(player).open();

                player.sendSystemMessage(Component.literal("[Mẹo] ").withStyle(ChatFormatting.LIGHT_PURPLE, ChatFormatting.BOLD)
                        .append(Component.literal("Cầm vật phẩm trên tay và gõ ").withStyle(ChatFormatting.GRAY))
                        .append(Component.literal("/" + alias + " sell <giá_xu> ").withStyle(ChatFormatting.YELLOW))
                        .append(Component.literal("để treo chợ (Hỗ trợ số lẻ ví dụ: 2.5 Xu)!").withStyle(ChatFormatting.GRAY)));
                return 1;
              })
              .then(Commands.literal("help")
                      .executes(context -> {
                        ServerPlayer player = context.getSource().getPlayerOrException();
                        player.sendSystemMessage(Component.literal("=== HƯỚNG DẪN CHỢ ĐEN NGƯỜI CHƠI ===").withStyle(ChatFormatting.DARK_PURPLE, ChatFormatting.BOLD));
                        player.sendSystemMessage(Component.literal("• /" + alias + " : ").withStyle(ChatFormatting.AQUA)
                                .append(Component.literal("Mở giao diện chợ để mua đồ của người khác.").withStyle(ChatFormatting.WHITE)));
                        player.sendSystemMessage(Component.literal("• /" + alias + " sell <giá_xu> : ").withStyle(ChatFormatting.AQUA)
                                .append(Component.literal("Cầm đồ trên tay, treo bán theo giá Xu (Ví dụ: 10 hoặc 1.5).").withStyle(ChatFormatting.WHITE)));
                        player.sendSystemMessage(Component.literal("• /" + alias + " help : ").withStyle(ChatFormatting.AQUA)
                                .append(Component.literal("Xem menu hướng dẫn này.").withStyle(ChatFormatting.WHITE)));
                        player.sendSystemMessage(Component.literal("====================================").withStyle(ChatFormatting.DARK_PURPLE));
                        return 1;
                      })
              )
              .then(Commands.literal("sell")
                      .then(Commands.argument("price", StringArgument.word())
                              .executes(context -> {
                                ServerPlayer player = context.getSource().getPlayerOrException();

                                double priceInXu = parseXuAmount(context, "price", 0.001);
                                if (priceInXu < 0) return 0;

                                long priceInHao = Math.round(priceInXu * 1000);

                                ItemStack itemInHand = player.getMainHandItem();

                                if (itemInHand.isEmpty()) {
                                  player.sendSystemMessage(Component.literal("Bạn phải cầm một vật phẩm trên tay mới có thể đăng bán!").withStyle(ChatFormatting.RED));
                                  return 0;
                                }

                                MarketItem listing = new MarketItem(
                                        UUID.randomUUID(),
                                        player.getUUID(),
                                        player.getScoreboardName(),
                                        itemInHand.copy(),
                                        priceInHao
                                );

                                KyoMarketState marketState = KyoMarketState.getServerState(player.level().getServer());
                                marketState.addListing(listing);

                                itemInHand.shrink(itemInHand.getCount());

                                player.sendSystemMessage(Component.literal("Đã treo chợ thành công với giá " + priceInXu + " Xu!").withStyle(ChatFormatting.GREEN));

                                player.level().getServer().getPlayerList().broadcastSystemMessage(
                                        Component.literal("").append(Component.literal("[Chợ Đen] ").withStyle(ChatFormatting.DARK_PURPLE, ChatFormatting.BOLD))
                                                .append(Component.literal(player.getScoreboardName() + " vừa treo bán một mặt hàng mới giá " + priceInXu + " Xu! Gõ ").withStyle(ChatFormatting.LIGHT_PURPLE))
                                                .append(Component.literal("/" + alias).withStyle(ChatFormatting.YELLOW))
                                                .append(Component.literal(" để vào xem ngay.").withStyle(ChatFormatting.LIGHT_PURPLE)),
                                        false
                                );

                                return 1;
                              })
                      )
              )
      );
    }
  }
}