package kyoeconomy;

import eu.pb4.placeholders.api.PlaceholderResult;
import eu.pb4.placeholders.api.Placeholders;
import kyoeconomy.audit.KyoEconomyAuditLog;
import kyoeconomy.command.KyoEconomyCommands;
import kyoeconomy.config.KyoEconomyConfig;
import kyoeconomy.config.ShopConfigManager;
import kyoeconomy.data.KyoEconomyState;
import kyoeconomy.data.KyoLeaderboardManager;
import kyoeconomy.data.KyoMarketState;
import kyoeconomy.lang.KyoLang;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Locale;
import java.util.Map;

public class KyoEconomy implements ModInitializer {
	public static final String MOD_ID = "kyoeconomy";
	public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

	@Override
	public void onInitialize() {
		LOGGER.info("[$] Kyo Economy đang khởi động...");

		// 1. Nạp cấu hình lệnh và gói ngôn ngữ (KyoLang) trước khi đăng ký lệnh
		KyoEconomyConfig.loadConfig();

		// Đăng ký hệ thống lệnh
		KyoEconomyCommands.register();

		// 2. Đăng ký các Placeholder (balance, rank, title) theo ngôn ngữ từng người chơi
		Placeholders.registerServer(Identifier.fromNamespaceAndPath(MOD_ID, "balance"), (context, argument) -> {
			if (context.player() == null) {
				return PlaceholderResult.invalid("Player object is null");
			}

			ServerPlayer player = context.serverPlayer();
			if (player == null) {
				return PlaceholderResult.invalid("ServerPlayer object is null");
			}

			MinecraftServer server = context.server() != null ? context.server() : player.level().getServer();
			if (server == null) {
				return PlaceholderResult.invalid("Minecraft server is null");
			}

			KyoEconomyState state = KyoEconomyState.getServerState(server);
			long totalHao = state.getBalance(player.getUUID());

			return PlaceholderResult.value(formatCompactMoney(player, totalHao));
		});

		Placeholders.registerServer(Identifier.fromNamespaceAndPath(MOD_ID, "rank"), (context, argument) -> {
			if (context.player() == null) {
				return PlaceholderResult.invalid("Player object is null");
			}

			ServerPlayer player = context.serverPlayer();
			if (player == null) {
				return PlaceholderResult.invalid("ServerPlayer object is null");
			}

			MinecraftServer server = context.server() != null ? context.server() : player.level().getServer();
			if (server == null) {
				return PlaceholderResult.invalid("Minecraft server is null");
			}

			int rank = KyoLeaderboardManager.getPlayerRank(server, player.getUUID());
			return PlaceholderResult.value(Component.literal(rank > 0 ? String.valueOf(rank) : "-"));
		});

		Placeholders.registerServer(Identifier.fromNamespaceAndPath(MOD_ID, "title"), (context, argument) -> {
			if (context.player() == null) {
				return PlaceholderResult.invalid("Player object is null");
			}

			ServerPlayer player = context.serverPlayer();
			if (player == null) {
				return PlaceholderResult.invalid("ServerPlayer object is null");
			}

			MinecraftServer server = context.server() != null ? context.server() : player.level().getServer();
			if (server == null) {
				return PlaceholderResult.invalid("Minecraft server is null");
			}

			return PlaceholderResult.value(KyoLeaderboardManager.getFormattedTitle(server, player));
		});

		// 3. Đợi Server khởi động xong để nạp dữ liệu Admin Shop, kiểm tra hàng hết hạn và khởi tạo cache xếp hạng
		ServerLifecycleEvents.SERVER_STARTED.register(server -> {
			ShopConfigManager.loadShop();
			KyoMarketState.getServerState(server).processExpiredListings(server);
			KyoLeaderboardManager.forceUpdate(server);
			LOGGER.info("[KyoEconomy] Cửa hàng máy chủ và Chợ Đen đã được đồng bộ dữ liệu thành công!");
		});

		// 3b. Xả trạng thái thị trường đang bẩn và toàn bộ hàng đợi Audit Log trước khi dừng server
		ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
			ShopConfigManager.flushMarketStateIfDirty();
			KyoEconomyAuditLog.flush();
		});

		// 4. Thông báo tổng kết bán hàng offline, Hòm Thư Chợ Đen và cập nhật danh hiệu khi đăng nhập
		ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
			ServerPlayer player = handler.getPlayer();
			KyoLeaderboardManager.forceUpdate(server);

			KyoMarketState marketState = KyoMarketState.getServerState(server);
			marketState.processExpiredListings(server);

			KyoMarketState.OfflineSaleSummary offlineSales = marketState.consumeOfflineSales(player.getUUID());
			if (offlineSales != null && offlineSales.soldCount() > 0) {
				player.sendSystemMessage(Component.empty()
								.append(Component.literal(KyoLang.tr(player, "gui.ah.broadcast.prefix")).withStyle(ChatFormatting.DARK_PURPLE, ChatFormatting.BOLD))
								.append(KyoLang.formatComponents(
												player, "gui.ah.offline_sales.notify",
												Map.of("{money}", KyoLang.formatMoneyComponent(player, offlineSales.totalEarnedHao())),
												"{count}", String.valueOf(offlineSales.soldCount())
								).withStyle(ChatFormatting.GREEN)));
			}

			int mailCount = marketState.countPlayerMail(player.getUUID());
			if (mailCount > 0) {
				String ahCmd = KyoEconomyConfig.CMD_AH.getFirst();
				long earliestMs = marketState.getEarliestMailRemainingMillis(player.getUUID());
				String timeLeftStr = formatDurationShort(player, earliestMs);

				player.sendSystemMessage(Component.empty()
								.append(Component.literal(KyoLang.tr(player, "gui.ah.broadcast.prefix")).withStyle(ChatFormatting.DARK_PURPLE, ChatFormatting.BOLD))
								.append(Component.literal(KyoLang.tr(
												player, "gui.ah.mail.login_notify",
												"{count}", String.valueOf(mailCount),
												"{time}", timeLeftStr,
												"{cmd}", ahCmd
								)).withStyle(ChatFormatting.YELLOW)));
			}
		});

		// 5. Đăng ký bộ đếm ngầm cho Sàn Chứng Khoán, Chợ Đen hết hạn và Leaderboard Phú Hộ
		ServerTickEvents.END_SERVER_TICK.register(server -> {
			ShopConfigManager.tick(server);
			KyoMarketState.tick(server);
			KyoLeaderboardManager.tick(server);
		});
	}

	private static String formatDurationShort(ServerPlayer player, long remainingMs) {
		long totalMinutes = Math.max(1L, remainingMs / 60_000L);
		long totalHours = totalMinutes / 60L;
		if (totalHours >= 24L) {
			return KyoLang.tr(
							player, "gui.ah.time_left_days",
							"{days}", String.valueOf(totalHours / 24L),
							"{hours}", String.valueOf(totalHours % 24L)
			);
		}
		return KyoLang.tr(
						player, "gui.ah.time_left",
						"{hours}", String.valueOf(totalHours),
						"{minutes}", String.valueOf(totalMinutes % 60L)
		);
	}

	public static MutableComponent formatCompactMoney(long totalHao) {
		return formatCompactMoney(null, totalHao);
	}

	// Rút gọn tiền tệ hiển thị trên Scoreboard / Tab List theo ngôn ngữ người chơi
	public static MutableComponent formatCompactMoney(ServerPlayer player, long totalHao) {
		double xu = totalHao / 1000.0;
		String formattedStr;

		if (xu >= 1_000_000_000_000.0) {
			formattedStr = String.format(Locale.ROOT, xu % 1_000_000_000_000.0 == 0 ? "%.0fT" : "%.1fT", xu / 1_000_000_000_000.0);
			return Component.literal(KyoLang.tr(player, "currency.compact_xu", "{amount}", formattedStr))
							.withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD);
		} else if (xu >= 1_000_000_000.0) {
			formattedStr = String.format(Locale.ROOT, xu % 1_000_000_000.0 == 0 ? "%.0fB" : "%.1fB", xu / 1_000_000_000.0);
			return Component.literal(KyoLang.tr(player, "currency.compact_xu", "{amount}", formattedStr))
							.withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD);
		} else if (xu >= 1_000_000.0) {
			formattedStr = String.format(Locale.ROOT, xu % 1_000_000.0 == 0 ? "%.0fM" : "%.1fM", xu / 1_000_000.0);
			return Component.literal(KyoLang.tr(player, "currency.compact_xu", "{amount}", formattedStr))
							.withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD);
		} else if (xu >= 1_000.0) {
			formattedStr = String.format(Locale.ROOT, xu % 1_000.0 == 0 ? "%.0fk" : "%.1fk", xu / 1_000.0);
			return Component.literal(KyoLang.tr(player, "currency.compact_xu", "{amount}", formattedStr))
							.withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD);
		}

		return KyoLang.formatMoneyComponent(player, totalHao);
	}
}