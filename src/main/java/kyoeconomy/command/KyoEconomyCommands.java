package kyoeconomy.command;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.context.CommandContext;
import kyoeconomy.audit.KyoEconomyAuditLog;
import kyoeconomy.config.KyoEconomyConfig;
import kyoeconomy.config.ShopConfigManager;
import kyoeconomy.data.KyoEconomyState;
import kyoeconomy.data.KyoLeaderboardManager;
import kyoeconomy.gui.KyoMarketGui;
import kyoeconomy.gui.KyoShopAdminGui;
import kyoeconomy.gui.KyoShopGui;
import kyoeconomy.lang.KyoLang;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandPermissionLevels;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.commands.arguments.StringArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Collection;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

public class KyoEconomyCommands {

  private static final Set<String> REGISTERED_LITERALS = new HashSet<>();
  private static final BigDecimal MAX_HAO_BD = BigDecimal.valueOf(Long.MAX_VALUE);
  private static final BigDecimal HALF_HAO_BD = new BigDecimal("0.5");
  private static final int MAX_INPUT_LENGTH = 64;
  private static volatile CommandDispatcher<CommandSourceStack> activeDispatcher;

  public static void register() {
    CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) -> {
      activeDispatcher = dispatcher;
      REGISTERED_LITERALS.clear();
      registerAll(dispatcher);
    });
  }

  public static void registerAll(CommandDispatcher<CommandSourceStack> dispatcher) {
    registerBal(dispatcher);
    registerPay(dispatcher);
    registerAdmin(dispatcher);
    registerShop(dispatcher);
    registerAh(dispatcher);
  }

  private static String resolveActorName(CommandSourceStack source) {
    if (source == null) return "unknown";
    if (source.getEntity() instanceof ServerPlayer player) {
      return player.getScoreboardName();
    }
    return "CONSOLE";
  }

  /**
   * Phân tích số Xu nhập từ lệnh sang Hào bằng BigDecimal để chặn tràn số long, NaN/Infinity và chuỗi mũ quá lớn.
   * Trả về -1L nếu dữ liệu không hợp lệ (đã gửi thông báo lỗi cho người gửi lệnh).
   */
  private static long parseXuToHao(CommandContext<CommandSourceStack> context, String argName, long minHao) {
    CommandSourceStack source = context.getSource();
    String raw = StringArgument.getString(context, argName);
    if (raw == null || raw.isBlank() || raw.length() > MAX_INPUT_LENGTH) {
      source.sendSystemMessage(Component.literal(KyoLang.tr(source, "cmd.error.invalid_number", "{input}", String.valueOf(raw))).withStyle(ChatFormatting.RED));
      return -1L;
    }

    String trimmed = raw.trim();
    String lower = trimmed.toLowerCase(Locale.ROOT);
    if (lower.equals("nan") || lower.equals("infinity") || lower.equals("+infinity") || lower.equals("-infinity")) {
      source.sendSystemMessage(Component.literal(KyoLang.tr(source, "cmd.error.nan_or_inf")).withStyle(ChatFormatting.RED));
      return -1L;
    }

    try {
      BigDecimal scaled = new BigDecimal(trimmed).movePointRight(3);
      if (scaled.compareTo(MAX_HAO_BD) > 0) {
        source.sendSystemMessage(Component.literal(KyoLang.tr(source, "cmd.error.nan_or_inf")).withStyle(ChatFormatting.RED));
        return -1L;
      }
      if (scaled.compareTo(BigDecimal.valueOf(minHao)) < 0) {
        String minStr = BigDecimal.valueOf(minHao).movePointLeft(3).stripTrailingZeros().toPlainString();
        source.sendSystemMessage(Component.literal(KyoLang.tr(source, "cmd.error.min_amount", "{min}", minStr)).withStyle(ChatFormatting.RED));
        return -1L;
      }
      if (scaled.signum() > 0 && scaled.compareTo(HALF_HAO_BD) < 0) {
        return 0L;
      }
      return scaled.setScale(0, RoundingMode.HALF_UP).longValueExact();
    } catch (NumberFormatException e) {
      source.sendSystemMessage(Component.literal(KyoLang.tr(source, "cmd.error.invalid_number", "{input}", raw)).withStyle(ChatFormatting.RED));
      return -1L;
    } catch (ArithmeticException e) {
      source.sendSystemMessage(Component.literal(KyoLang.tr(source, "cmd.error.nan_or_inf")).withStyle(ChatFormatting.RED));
      return -1L;
    }
  }

  // 1. LỆNH XEM TIỀN (/bal)
  private static void registerBal(CommandDispatcher<CommandSourceStack> dispatcher) {
    for (String alias : KyoEconomyConfig.CMD_BAL) {
      if (!REGISTERED_LITERALS.add(alias)) continue;
      dispatcher.register(Commands.literal(alias)
              .executes(context -> {
                ServerPlayer player = context.getSource().getPlayerOrException();
                KyoEconomyState state = KyoEconomyState.getServerState(context.getSource().getServer());
                long totalHao = state.getBalance(player.getUUID());

                player.sendSystemMessage(Component.literal(KyoLang.tr(player, "cmd.bal.self")).withStyle(ChatFormatting.GRAY)
                        .append(Component.literal(KyoLang.formatMoney(player, totalHao)).withStyle(ChatFormatting.GOLD)));
                return 1;
              })
              .then(Commands.argument("target", EntityArgument.player())
                      .executes(context -> {
                        CommandSourceStack source = context.getSource();
                        ServerPlayer target = EntityArgument.getPlayer(context, "target");
                        KyoEconomyState state = KyoEconomyState.getServerState(source.getServer());
                        long totalHao = state.getBalance(target.getUUID());

                        source.sendSystemMessage(Component.literal(KyoLang.tr(source, "cmd.bal.other", "{player}", target.getScoreboardName())).withStyle(ChatFormatting.GRAY)
                                .append(Component.literal(KyoLang.formatMoney(source, totalHao)).withStyle(ChatFormatting.GOLD)));
                        return 1;
                      })
              )
      );
    }
  }

  // 2. LỆNH CHUYỂN TIỀN (/pay)
  private static void registerPay(CommandDispatcher<CommandSourceStack> dispatcher) {
    for (String alias : KyoEconomyConfig.CMD_PAY) {
      if (!REGISTERED_LITERALS.add(alias)) continue;
      dispatcher.register(Commands.literal(alias)
              .then(Commands.argument("player", EntityArgument.player())
                      .then(Commands.argument("amount", StringArgument.word())
                              .executes(context -> {
                                ServerPlayer source = context.getSource().getPlayerOrException();
                                ServerPlayer target = EntityArgument.getPlayer(context, "player");

                                long amountInHao = parseXuToHao(context, "amount", 1L);
                                if (amountInHao < 0L) return 0;

                                if (source.getUUID().equals(target.getUUID())) {
                                  source.sendSystemMessage(Component.literal(KyoLang.tr(source, "cmd.error.self_pay")).withStyle(ChatFormatting.RED));
                                  return 0;
                                }

                                KyoEconomyState state = KyoEconomyState.getServerState(context.getSource().getServer());
                                long senderBefore = Math.max(0L, state.getBalance(source.getUUID()));
                                if (senderBefore < amountInHao) {
                                  source.sendSystemMessage(Component.literal(KyoLang.tr(source, "cmd.error.not_enough_money")).withStyle(ChatFormatting.RED));
                                  KyoEconomyAuditLog.logRejected("CMD_PAY", source.getUUID(), "to=" + target.getUUID() + " insufficient=" + amountInHao);
                                  return 0;
                                }

                                long receiverBefore = Math.max(0L, state.getBalance(target.getUUID()));
                                if (Long.MAX_VALUE - receiverBefore < amountInHao) {
                                  source.sendSystemMessage(Component.literal(KyoLang.tr(source, "cmd.error.nan_or_inf")).withStyle(ChatFormatting.RED));
                                  KyoEconomyAuditLog.logRejected("CMD_PAY_OVERFLOW", target.getUUID(), "from=" + source.getUUID() + " amountHao=" + amountInHao);
                                  return 0;
                                }

                                if (!state.removeBalance(source.getUUID(), amountInHao)) {
                                  source.sendSystemMessage(Component.literal(KyoLang.tr(source, "cmd.error.not_enough_money")).withStyle(ChatFormatting.RED));
                                  return 0;
                                }

                                state.addBalance(target.getUUID(), amountInHao);
                                long senderAfter = state.getBalance(source.getUUID());
                                long receiverAfter = state.getBalance(target.getUUID());

                                KyoEconomyAuditLog.logTransfer(
                                        "CMD_PAY",
                                        source.getUUID(), source.getScoreboardName(), senderBefore, senderAfter,
                                        target.getUUID(), target.getScoreboardName(), receiverBefore, receiverAfter,
                                        amountInHao
                                );

                                source.sendSystemMessage(Component.literal(KyoLang.tr(
                                        source, "cmd.pay.sent",
                                        "{money}", KyoLang.formatMoney(source, amountInHao),
                                        "{player}", target.getScoreboardName()
                                )).withStyle(ChatFormatting.GREEN));

                                target.sendSystemMessage(Component.literal(KyoLang.tr(
                                        target, "cmd.pay.received",
                                        "{money}", KyoLang.formatMoney(target, amountInHao),
                                        "{player}", source.getScoreboardName()
                                )).withStyle(ChatFormatting.GREEN));
                                return 1;
                              })
                      )
              )
      );
    }
  }

  // 3. LỆNH ADMIN QUẢN LÝ KINH TẾ & SHOP (/eco)
  private static void registerAdmin(CommandDispatcher<CommandSourceStack> dispatcher) {
    for (String alias : KyoEconomyConfig.CMD_ECO) {
      if (!REGISTERED_LITERALS.add(alias)) continue;
      dispatcher.register(Commands.literal(alias)
              .requires(Commands.hasPermission(CommandPermissionLevels.LEVEL_GAMEMASTERS))
              .then(Commands.literal("config")
                      .executes(context -> {
                        ServerPlayer admin = context.getSource().getPlayerOrException();
                        new KyoShopAdminGui(admin).open();
                        return 1;
                      })
              )
              .then(Commands.literal("help")
                      .executes(context -> {
                        CommandSourceStack source = context.getSource();
                        source.sendSystemMessage(Component.literal(KyoLang.tr(source, "cmd.help.header")).withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD));
                        source.sendSystemMessage(Component.literal(KyoLang.tr(source, "cmd.help.bal", "{cmd}", KyoEconomyConfig.CMD_BAL.getFirst())).withStyle(ChatFormatting.YELLOW));
                        source.sendSystemMessage(Component.literal(KyoLang.tr(source, "cmd.help.pay", "{cmd}", KyoEconomyConfig.CMD_PAY.getFirst())).withStyle(ChatFormatting.YELLOW));
                        source.sendSystemMessage(Component.literal(KyoLang.tr(source, "cmd.help.shop", "{cmd}", KyoEconomyConfig.CMD_SHOP.getFirst())).withStyle(ChatFormatting.YELLOW));
                        source.sendSystemMessage(Component.literal(KyoLang.tr(source, "cmd.help.ah", "{cmd}", KyoEconomyConfig.CMD_AH.getFirst())).withStyle(ChatFormatting.YELLOW));
                        source.sendSystemMessage(Component.literal(KyoLang.tr(source, "cmd.help.admin", "{cmd}", alias)).withStyle(ChatFormatting.RED));
                        return 1;
                      })
              )
              .then(Commands.literal("reload")
                      .executes(context -> {
                        CommandSourceStack source = context.getSource();
                        MinecraftServer server = source.getServer();
                        KyoEconomyConfig.loadConfig();
                        ShopConfigManager.loadShop();
                        KyoLeaderboardManager.forceUpdate(server);

                        if (activeDispatcher != null) {
                          registerAll(activeDispatcher);
                        }
                        for (ServerPlayer online : server.getPlayerList().getPlayers()) {
                          server.getCommands().sendCommands(online);
                        }

                        KyoEconomyAuditLog.logMarket("CMD_ECO_RELOAD", "by=" + resolveActorName(source));
                        source.sendSystemMessage(Component.literal(KyoLang.tr(source, "cmd.eco.reload")).withStyle(ChatFormatting.GREEN));
                        return 1;
                      })
              )
              .then(Commands.literal("add")
                      .then(Commands.argument("players", EntityArgument.players())
                              .then(Commands.argument("amount", StringArgument.word())
                                      .executes(context -> {
                                        CommandSourceStack source = context.getSource();
                                        long amountInHao = parseXuToHao(context, "amount", 1L);
                                        if (amountInHao < 0L) return 0;

                                        String actorName = resolveActorName(source);
                                        Collection<ServerPlayer> targets = EntityArgument.getPlayers(context, "players");
                                        KyoEconomyState state = KyoEconomyState.getServerState(source.getServer());
                                        int affected = 0;

                                        for (ServerPlayer target : targets) {
                                          long before = Math.max(0L, state.getBalance(target.getUUID()));
                                          long safeAdd = (Long.MAX_VALUE - before < amountInHao) ? (Long.MAX_VALUE - before) : amountInHao;
                                          if (safeAdd > 0L) {
                                            state.addBalance(target.getUUID(), safeAdd);
                                          }
                                          long after = state.getBalance(target.getUUID());
                                          String note = "by=" + actorName + (safeAdd < amountInHao ? " clamped_requested=" + amountInHao : "");
                                          KyoEconomyAuditLog.logMoney("CMD_ECO_ADD", target.getUUID(), target.getScoreboardName(), safeAdd, before, after, note);

                                          source.sendSystemMessage(Component.literal(KyoLang.tr(
                                                  source, "cmd.eco.add",
                                                  "{money}", KyoLang.formatMoney(source, safeAdd),
                                                  "{player}", target.getScoreboardName()
                                          )).withStyle(ChatFormatting.GREEN));
                                          affected++;
                                        }
                                        return affected;
                                      })
                              )
                      )
              )
              .then(Commands.literal("remove")
                      .then(Commands.argument("players", EntityArgument.players())
                              .then(Commands.argument("amount", StringArgument.word())
                                      .executes(context -> {
                                        CommandSourceStack source = context.getSource();
                                        long amountInHao = parseXuToHao(context, "amount", 1L);
                                        if (amountInHao < 0L) return 0;

                                        String actorName = resolveActorName(source);
                                        Collection<ServerPlayer> targets = EntityArgument.getPlayers(context, "players");
                                        KyoEconomyState state = KyoEconomyState.getServerState(source.getServer());
                                        int affected = 0;

                                        for (ServerPlayer target : targets) {
                                          long before = state.getBalance(target.getUUID());
                                          if (state.removeBalance(target.getUUID(), amountInHao)) {
                                            long after = state.getBalance(target.getUUID());
                                            KyoEconomyAuditLog.logMoney("CMD_ECO_REMOVE", target.getUUID(), target.getScoreboardName(), -amountInHao, before, after, "by=" + actorName);
                                            source.sendSystemMessage(Component.literal(KyoLang.tr(
                                                    source, "cmd.eco.remove",
                                                    "{money}", KyoLang.formatMoney(source, amountInHao),
                                                    "{player}", target.getScoreboardName()
                                            )).withStyle(ChatFormatting.RED));
                                            affected++;
                                          } else {
                                            KyoEconomyAuditLog.logRejected("CMD_ECO_REMOVE", target.getUUID(), "by=" + actorName + " requested=" + amountInHao + " bal=" + before);
                                            source.sendSystemMessage(Component.literal(KyoLang.tr(source, "cmd.error.not_enough_money")).withStyle(ChatFormatting.RED));
                                          }
                                        }
                                        return affected;
                                      })
                              )
                      )
              )
              .then(Commands.literal("set")
                      .then(Commands.argument("players", EntityArgument.players())
                              .then(Commands.argument("amount", StringArgument.word())
                                      .executes(context -> {
                                        CommandSourceStack source = context.getSource();
                                        long amountInHao = parseXuToHao(context, "amount", 0L);
                                        if (amountInHao < 0L) return 0;

                                        String actorName = resolveActorName(source);
                                        Collection<ServerPlayer> targets = EntityArgument.getPlayers(context, "players");
                                        KyoEconomyState state = KyoEconomyState.getServerState(source.getServer());

                                        for (ServerPlayer target : targets) {
                                          long before = state.getBalance(target.getUUID());
                                          state.setBalance(target.getUUID(), amountInHao);
                                          long safeDelta = amountInHao - Math.max(0L, before);
                                          KyoEconomyAuditLog.logMoney("CMD_ECO_SET", target.getUUID(), target.getScoreboardName(), safeDelta, before, amountInHao, "by=" + actorName);

                                          source.sendSystemMessage(Component.literal(KyoLang.tr(
                                                  source, "cmd.eco.set",
                                                  "{player}", target.getScoreboardName(),
                                                  "{money}", KyoLang.formatMoney(source, amountInHao)
                                          )).withStyle(ChatFormatting.GREEN));
                                        }
                                        return targets.size();
                                      })
                              )
                      )
              )
      );
    }
  }

  // 4. LỆNH CỬA HÀNG NGƯỜI CHƠI (/shop)
  private static void registerShop(CommandDispatcher<CommandSourceStack> dispatcher) {
    for (String alias : KyoEconomyConfig.CMD_SHOP) {
      if (!REGISTERED_LITERALS.add(alias)) continue;
      dispatcher.register(Commands.literal(alias)
              .executes(context -> {
                ServerPlayer player = context.getSource().getPlayerOrException();
                new KyoShopGui(player).open();
                return 1;
              })
      );
    }
  }

  // 5. LỆNH CHỢ ĐEN NGƯỜI CHƠI (/ah [mail])
  private static void registerAh(CommandDispatcher<CommandSourceStack> dispatcher) {
    for (String alias : KyoEconomyConfig.CMD_AH) {
      if (!REGISTERED_LITERALS.add(alias)) continue;
      dispatcher.register(Commands.literal(alias)
              .executes(context -> {
                ServerPlayer player = context.getSource().getPlayerOrException();
                new KyoMarketGui(player).open();
                return 1;
              })
              .then(Commands.literal("mail")
                      .executes(context -> {
                        ServerPlayer player = context.getSource().getPlayerOrException();
                        new KyoMarketGui(player, KyoMarketGui.ViewMode.MAILBOX).open();
                        return 1;
                      })
              )
      );
    }
  }
}