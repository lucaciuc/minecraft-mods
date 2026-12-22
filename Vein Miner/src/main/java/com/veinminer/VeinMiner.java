package com.veinminer;

import com.veinminer.network.AutoMinePayload;
import com.veinminer.network.ConfigPayload;
import com.veinminer.network.OreAwarenessPayload;
import com.veinminer.network.SaveConfigPayload;
import com.veinminer.network.SelectShapePayload;
import com.veinminer.network.VeinActivationPayload;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.BooleanArgument;
import net.minecraft.commands.arguments.IntegerArgument;
import net.minecraft.commands.arguments.blocks.BlockStateArgument;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.PermissionCheck;
import net.minecraft.server.permissions.Permissions;
import net.minecraft.world.level.block.Block;

import java.util.Map;
import java.util.function.Predicate;

public class VeinMiner implements ModInitializer {

    private static void broadcastConfig(MinecraftServer server) {
        if (server == null) return;
        String json = VeinMinerConfig.get().toNetworkJson();
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            ServerPlayNetworking.send(p, new ConfigPayload(json));
        }
    }

    @Override
    public void onInitialize() {
        // Ensure config is loaded and defaults populated
        VeinMinerConfig.get().populateDefaults();

        PlayerBlockBreakEvents.BEFORE.register(VeinMiningLogic::onBlockBreak);
        UseBlockCallback.EVENT.register(VeinUndoAndTools::onUseBlock);

        PayloadTypeRegistry.clientboundPlay().register(ConfigPayload.TYPE, ConfigPayload.STREAM_CODEC);
        PayloadTypeRegistry.clientboundPlay().register(OreAwarenessPayload.TYPE, OreAwarenessPayload.STREAM_CODEC);
        PayloadTypeRegistry.serverboundPlay().register(SaveConfigPayload.TYPE, SaveConfigPayload.STREAM_CODEC);
        PayloadTypeRegistry.serverboundPlay().register(AutoMinePayload.TYPE, AutoMinePayload.STREAM_CODEC);
        PayloadTypeRegistry.serverboundPlay().register(SelectShapePayload.TYPE, SelectShapePayload.STREAM_CODEC);
        PayloadTypeRegistry.serverboundPlay().register(VeinActivationPayload.TYPE, VeinActivationPayload.STREAM_CODEC);

        ServerPlayNetworking.registerGlobalReceiver(SaveConfigPayload.TYPE, (payload, context) -> {
            Predicate<CommandSourceStack> opCheck = Commands.hasPermission(new PermissionCheck.Require(Permissions.COMMANDS_GAMEMASTER));
            if (context.server().isSingleplayer() || opCheck.test(context.player().createCommandSourceStack())) {
                VeinMinerConfig.get().loadFromJson(payload.json(), true);
                broadcastConfig(context.server());
            } else {
                context.player().sendSystemMessage(Component.literal("§cYou need OP permission to change VeinMiner config on this server."));
                ServerPlayNetworking.send(context.player(), new ConfigPayload(VeinMinerConfig.get().toNetworkJson()));
            }
        });

        ServerPlayNetworking.registerGlobalReceiver(AutoMinePayload.TYPE, (payload, context) -> {
            context.server().execute(() -> AutoMinerLogic.startScan(context.player()));
        });

        ServerPlayNetworking.registerGlobalReceiver(SelectShapePayload.TYPE, (payload, context) -> {
            context.server().execute(() -> VeinMiningLogic.setPlayerShape(context.player(), payload.shapeId(), payload.tunnelDepth()));
        });

        ServerPlayNetworking.registerGlobalReceiver(VeinActivationPayload.TYPE, (payload, context) -> {
            context.server().execute(() -> VeinMiningLogic.setPlayerActivation(context.player(), payload.customKeyBound(), payload.customKeyDown()));
        });

        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
            VeinMiningLogic.clearPlayerShape(handler.getPlayer().getUUID());
            VeinMiningLogic.clearPlayerActivation(handler.getPlayer().getUUID());
        });

        VeinMiningLogic.initialize();
        AutoMinerLogic.initialize();
        OreAwarenessLogic.initialize();

        ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
            VeinMiningLogic.resetRuntimeState();
            AutoMinerLogic.resetRuntimeState();
            OreAwarenessLogic.resetRuntimeState();
        });

        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
            sender.sendPacket(new ConfigPayload(VeinMinerConfig.get().toNetworkJson()));
        });

        CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) -> {
            Predicate<CommandSourceStack> op = Commands.hasPermission(new PermissionCheck.Require(Permissions.COMMANDS_GAMEMASTER));
            // Permission is checked per subcommand (not on the root) so that "automine" stays open to everyone,
            // like the Automine keybind.
            dispatcher.register(Commands.literal("veinminer")
                    .then(Commands.literal("add").requires(op)
                            .then(Commands.literal("block")
                                    .then(Commands.argument("block", BlockStateArgument.block())
                                            .then(Commands.argument("limit", IntegerArgument.integer(1, 1024))
                                                    .executes(context -> {
                                                        Block block = BlockStateArgument.getBlock(context, "block").getState().getBlock();
                                                        int limit = IntegerArgument.getInteger(context, "limit");
                                                        String blockId = BuiltInRegistries.BLOCK.getKey(block).toString();

                                                        VeinMinerConfig.get().blockLimits.put(blockId, limit);
                                                        VeinMinerConfig.get().disabledBlocks.remove(blockId);
                                                        VeinMinerConfig.get().save();
                                                        broadcastConfig(context.getSource().getServer());

                                                        context.getSource().sendSuccess(() -> Component.literal("Added " + blockId + " to VeinMiner with limit " + limit), false);
                                                        return 1;
                                                    })
                                            )
                                    )
                            )
                    )
                    .then(Commands.literal("remove").requires(op)
                            .then(Commands.literal("block")
                                    .then(Commands.argument("block", BlockStateArgument.block())
                                            .executes(context -> {
                                                Block block = BlockStateArgument.getBlock(context, "block").getState().getBlock();
                                                String blockId = BuiltInRegistries.BLOCK.getKey(block).toString();

                                                if (!VeinMinerConfig.get().disabledBlocks.contains(blockId)) {
                                                    VeinMinerConfig.get().disabledBlocks.add(blockId);
                                                }
                                                VeinMinerConfig.get().blockLimits.remove(blockId);
                                                VeinMinerConfig.get().setBlockDamagePerBlockOverride(blockId, null);
                                                VeinMinerConfig.get().save();
                                                broadcastConfig(context.getSource().getServer());
                                                context.getSource().sendSuccess(() -> Component.literal("Disabled/Removed " + blockId + " from VeinMiner"), false);
                                                return 1;
                                            })
                                    )
                            )
                    )
                    .then(Commands.literal("update").requires(op)
                            .then(Commands.literal("all")
                                    .then(Commands.argument("limit", IntegerArgument.integer(1, 1024))
                                            .executes(context -> {
                                                int limit = IntegerArgument.getInteger(context, "limit");
                                                for (String blockId : VeinMinerConfig.get().blockLimits.keySet()) {
                                                    VeinMinerConfig.get().blockLimits.put(blockId, limit);
                                                }
                                                VeinMinerConfig.get().save();
                                                broadcastConfig(context.getSource().getServer());

                                                context.getSource().sendSuccess(() -> Component.literal("Updated all blocks limit to " + limit), false);
                                                return 1;
                                            })
                                    )
                            )
                            .then(Commands.literal("block")
                                    .then(Commands.argument("block", BlockStateArgument.block())
                                            .then(Commands.argument("limit", IntegerArgument.integer(1, 1024))
                                                    .executes(context -> {
                                                        Block block = BlockStateArgument.getBlock(context, "block").getState().getBlock();
                                                        int limit = IntegerArgument.getInteger(context, "limit");
                                                        String blockId = BuiltInRegistries.BLOCK.getKey(block).toString();

                                                        VeinMinerConfig.get().blockLimits.put(blockId, limit);
                                                        VeinMinerConfig.get().disabledBlocks.remove(blockId);
                                                        VeinMinerConfig.get().save();
                                                        broadcastConfig(context.getSource().getServer());

                                                        context.getSource().sendSuccess(() -> Component.literal("Updated " + blockId + " limit to " + limit), false);
                                                        return 1;
                                                    })
                                            )
                                    )
                            )
                    )
                    .then(Commands.literal("globalLimit").requires(op)
                            .then(Commands.argument("limit", IntegerArgument.integer(1, 1024))
                                    .executes(context -> {
                                        int limit = IntegerArgument.getInteger(context, "limit");
                                        VeinMinerConfig.get().maxVeinSize = limit;
                                        VeinMinerConfig.get().save();
                                        broadcastConfig(context.getSource().getServer());

                                        context.getSource().sendSuccess(() -> Component.literal("Global VeinMiner limit set to " + limit), false);
                                        return 1;
                                    })
                            )
                    )
                    .then(Commands.literal("damagePerBlock").requires(op)
                            .then(Commands.argument("value", BooleanArgument.bool())
                                    .executes(context -> {
                                        boolean value = BooleanArgument.getBool(context, "value");
                                        VeinMinerConfig.get().damagePerBlock = value;
                                        VeinMinerConfig.get().save();
                                        broadcastConfig(context.getSource().getServer());

                                        context.getSource().sendSuccess(() -> Component.literal("VeinMiner global damagePerBlock set to " + value), false);
                                        return 1;
                                    })
                            )
                            .then(Commands.literal("block")
                                    .then(Commands.argument("block", BlockStateArgument.block())
                                            .then(Commands.argument("value", BooleanArgument.bool())
                                                    .executes(context -> {
                                                        Block block = BlockStateArgument.getBlock(context, "block").getState().getBlock();
                                                        boolean value = BooleanArgument.getBool(context, "value");
                                                        String blockId = BuiltInRegistries.BLOCK.getKey(block).toString();
                                                        VeinMinerConfig.get().setBlockDamagePerBlockOverride(blockId, value);
                                                        VeinMinerConfig.get().save();
                                                        broadcastConfig(context.getSource().getServer());

                                                        context.getSource().sendSuccess(() -> Component.literal("VeinMiner damagePerBlock override for " + blockId + " set to " + value), false);
                                                        return 1;
                                                    })
                                            )
                                            .then(Commands.literal("default")
                                                    .executes(context -> {
                                                        Block block = BlockStateArgument.getBlock(context, "block").getState().getBlock();
                                                        String blockId = BuiltInRegistries.BLOCK.getKey(block).toString();
                                                        VeinMinerConfig.get().setBlockDamagePerBlockOverride(blockId, null);
                                                        VeinMinerConfig.get().save();
                                                        broadcastConfig(context.getSource().getServer());

                                                        context.getSource().sendSuccess(() -> Component.literal("VeinMiner damagePerBlock for " + blockId + " reset to global default"), false);
                                                        return 1;
                                                    })
                                            )
                                    )
                            )
                    )
                    .then(Commands.literal("safetyNet").requires(op)
                            .then(Commands.argument("value", BooleanArgument.bool())
                                    .executes(context -> {
                                        boolean value = BooleanArgument.getBool(context, "value");
                                        VeinMinerConfig.get().preventToolBreak = value;
                                        VeinMinerConfig.get().save();
                                        broadcastConfig(context.getSource().getServer());

                                        context.getSource().sendSuccess(() -> Component.literal("VeinMiner preventToolBreak set to " + value), false);
                                        return 1;
                                    })
                            )
                    )
                    .then(Commands.literal("automineOpOnly").requires(op)
                            .then(Commands.argument("value", BooleanArgument.bool())
                                    .executes(context -> {
                                        boolean value = BooleanArgument.getBool(context, "value");
                                        VeinMinerConfig.get().autoMineOpOnly = value;
                                        VeinMinerConfig.get().save();
                                        broadcastConfig(context.getSource().getServer());

                                        context.getSource().sendSuccess(() -> Component.literal("VeinMiner autoMineOpOnly set to " + value), false);
                                        return 1;
                                    })
                            )
                    )
                    .then(Commands.literal("automine")
                            .executes(context -> {
                                // startScan checks autoMineOpOnly itself, so the keybind and this command behave the same.
                                AutoMinerLogic.startScan(context.getSource().getPlayerOrException());
                                return 1;
                            })
                    )
                    .then(Commands.literal("automineLimit").requires(op)
                            .then(Commands.literal("all")
                                    .executes(context -> {
                                        VeinMinerConfig.get().autoMineMaxBlocks = 0;
                                        VeinMinerConfig.get().save();
                                        broadcastConfig(context.getSource().getServer());
                                        context.getSource().sendSuccess(() -> Component.literal("Automine global max blocks reset to default (All)"), false);
                                        return 1;
                                    })
                            )
                            .then(Commands.argument("limit", IntegerArgument.integer(1, 1024))
                                    .executes(context -> {
                                        int limit = IntegerArgument.getInteger(context, "limit");
                                        VeinMinerConfig.get().autoMineMaxBlocks = limit;
                                        VeinMinerConfig.get().save();
                                        broadcastConfig(context.getSource().getServer());
                                        context.getSource().sendSuccess(() -> Component.literal("Automine global max blocks set to " + limit), false);
                                        return 1;
                                    })
                            )
                            .then(Commands.literal("block")
                                    .then(Commands.argument("block", BlockStateArgument.block())
                                            .then(Commands.argument("limit", IntegerArgument.integer(1, 1024))
                                                    .executes(context -> {
                                                        Block block = BlockStateArgument.getBlock(context, "block").getState().getBlock();
                                                        int limit = IntegerArgument.getInteger(context, "limit");
                                                        String blockId = BuiltInRegistries.BLOCK.getKey(block).toString();
                                                        VeinMinerConfig.get().setAutoMineTargetLimit(blockId, limit);
                                                        VeinMinerConfig.get().save();
                                                        broadcastConfig(context.getSource().getServer());
                                                        context.getSource().sendSuccess(() -> Component.literal("Automine max blocks for " + blockId + " set to " + limit), false);
                                                        return 1;
                                                    })
                                            )
                                            .then(Commands.literal("default")
                                                    .executes(context -> {
                                                        Block block = BlockStateArgument.getBlock(context, "block").getState().getBlock();
                                                        String blockId = BuiltInRegistries.BLOCK.getKey(block).toString();
                                                        VeinMinerConfig.get().setAutoMineTargetLimit(blockId, null);
                                                        VeinMinerConfig.get().save();
                                                        broadcastConfig(context.getSource().getServer());
                                                        context.getSource().sendSuccess(() -> Component.literal("Automine max blocks for " + blockId + " reset to global default"), false);
                                                        return 1;
                                                    })
                                            )
                                    )
                            )
                    )
                    .then(Commands.literal("oreAwareness").requires(op)
                            .then(Commands.argument("value", BooleanArgument.bool())
                                    .executes(context -> {
                                        boolean value = BooleanArgument.getBool(context, "value");
                                        VeinMinerConfig.get().oreAwareness = value;
                                        VeinMinerConfig.get().save();
                                        broadcastConfig(context.getSource().getServer());

                                        context.getSource().sendSuccess(() -> Component.literal("VeinMiner oreAwareness set to " + value), false);
                                        return 1;
                                    })
                            )
                    )
                    .then(Commands.literal("undo")
                            .executes(context -> {
                                return VeinUndoAndTools.performUndo(context.getSource().getPlayerOrException()) > 0 ? 1 : 0;
                            })
                    )
                    .then(Commands.literal("force")
                            .executes(context -> {
                                ServerPlayer p = context.getSource().getPlayerOrException();
                                VeinMiningLogic.armForceNextBreak(p);
                                p.sendOverlayMessage(Component.literal("§bVeinMiner Force: next block break will vein-mine regardless of whitelist/activation!"));
                                return 1;
                            })
                    )
                    .then(Commands.literal("activation").requires(op)
                            .then(Commands.literal("sneak_enable").executes(ctx -> setActivationMode(ctx.getSource(), VeinMinerConfig.ActivationMode.SNEAK_ENABLE)))
                            .then(Commands.literal("sneak_disable").executes(ctx -> setActivationMode(ctx.getSource(), VeinMinerConfig.ActivationMode.SNEAK_DISABLE)))
                            .then(Commands.literal("always").executes(ctx -> setActivationMode(ctx.getSource(), VeinMinerConfig.ActivationMode.ALWAYS)))
                    )
                    .then(Commands.literal("durabilityReserve").requires(op)
                            .then(Commands.argument("points", IntegerArgument.integer(VeinMinerConfig.MIN_DURABILITY_RESERVE, VeinMinerConfig.MAX_DURABILITY_RESERVE))
                                    .executes(ctx -> {
                                        int pts = IntegerArgument.getInteger(ctx, "points");
                                        VeinMinerConfig.get().durabilityReserve = pts;
                                        VeinMinerConfig.get().save();
                                        broadcastConfig(ctx.getSource().getServer());
                                        ctx.getSource().sendSuccess(() -> Component.literal("VeinMiner durability reserve set to " + pts), false);
                                        return 1;
                                    })
                            )
                    )
                    .then(Commands.literal("durabilityReservePercent").requires(op)
                            .then(Commands.argument("percent", IntegerArgument.integer(VeinMinerConfig.MIN_DURABILITY_PERCENT, VeinMinerConfig.MAX_DURABILITY_PERCENT))
                                    .executes(ctx -> {
                                        int pct = IntegerArgument.getInteger(ctx, "percent");
                                        VeinMinerConfig.get().durabilityReservePercent = pct;
                                        VeinMinerConfig.get().save();
                                        broadcastConfig(ctx.getSource().getServer());
                                        ctx.getSource().sendSuccess(() -> Component.literal("VeinMiner durability reserve percent set to " + pct + "%"), false);
                                        return 1;
                                    })
                            )
                    )
                    .then(Commands.literal("maxTickMillis").requires(op)
                            .then(Commands.argument("ms", IntegerArgument.integer(VeinMinerConfig.MIN_MAX_TICK_MILLIS, VeinMinerConfig.MAX_MAX_TICK_MILLIS))
                                    .executes(ctx -> {
                                        int ms = IntegerArgument.getInteger(ctx, "ms");
                                        VeinMinerConfig.get().maxTickMillis = ms;
                                        VeinMinerConfig.get().save();
                                        broadcastConfig(ctx.getSource().getServer());
                                        ctx.getSource().sendSuccess(() -> Component.literal("VeinMiner tick time guard set to " + ms + " ms"), false);
                                        return 1;
                                    })
                            )
                    )
                    .then(Commands.literal("bridgeGap").requires(op)
                            .then(Commands.argument("value", BooleanArgument.bool())
                                    .executes(ctx -> {
                                        boolean v = BooleanArgument.getBool(ctx, "value");
                                        VeinMinerConfig.get().bridgeOneBlockGap = v;
                                        VeinMinerConfig.get().save();
                                        broadcastConfig(ctx.getSource().getServer());
                                        ctx.getSource().sendSuccess(() -> Component.literal("VeinMiner bridgeOneBlockGap set to " + v), false);
                                        return 1;
                                    })
                            )
                    )
                    .then(Commands.literal("groupDyed").requires(op)
                            .then(Commands.argument("value", BooleanArgument.bool())
                                    .executes(ctx -> {
                                        boolean v = BooleanArgument.getBool(ctx, "value");
                                        VeinMinerConfig.get().groupDyedBlocks = v;
                                        VeinMinerConfig.get().save();
                                        broadcastConfig(ctx.getSource().getServer());
                                        ctx.getSource().sendSuccess(() -> Component.literal("VeinMiner groupDyedBlocks set to " + v), false);
                                        return 1;
                                    })
                            )
                    )
                    .then(Commands.literal("massRightClick").requires(op)
                            .then(Commands.argument("value", BooleanArgument.bool())
                                    .executes(ctx -> {
                                        boolean v = BooleanArgument.getBool(ctx, "value");
                                        VeinMinerConfig.get().enableMassRightClick = v;
                                        VeinMinerConfig.get().save();
                                        broadcastConfig(ctx.getSource().getServer());
                                        ctx.getSource().sendSuccess(() -> Component.literal("VeinMiner enableMassRightClick set to " + v), false);
                                        return 1;
                                    })
                            )
                    )
                    .then(Commands.literal("claimCompat").requires(op)
                            .then(Commands.argument("value", BooleanArgument.bool())
                                    .executes(ctx -> {
                                        boolean v = BooleanArgument.getBool(ctx, "value");
                                        VeinMinerConfig.get().fireBreakEventsPerBlock = v;
                                        VeinMinerConfig.get().save();
                                        broadcastConfig(ctx.getSource().getServer());
                                        ctx.getSource().sendSuccess(() -> Component.literal("VeinMiner fireBreakEventsPerBlock set to " + v), false);
                                        return 1;
                                    })
                            )
                    )
                    .then(Commands.literal("list").requires(op)
                            .executes(context -> {
                                StringBuilder sb = new StringBuilder();
                                sb.append("VeinMiner Blocks:\n");
                                if (VeinMinerConfig.get().blockLimits.isEmpty() && VeinMinerConfig.get().disabledBlocks.isEmpty()) {
                                    sb.append("No custom blocks configured (defaults apply).");
                                } else {
                                    for (Map.Entry<String, Integer> entry : VeinMinerConfig.get().blockLimits.entrySet()) {
                                        boolean isDisabled = VeinMinerConfig.get().disabledBlocks.contains(entry.getKey());
                                        Boolean dmgOverride = VeinMinerConfig.get().getBlockDamagePerBlockOverride(entry.getKey());
                                        String dmgNote = dmgOverride != null ? " [Dmg/Block: " + (dmgOverride ? "ON" : "OFF") + "]" : "";
                                        if (isDisabled) {
                                            sb.append(" - ").append(entry.getKey()).append(" (DISABLED) [Limit: ").append(entry.getValue()).append("]").append(dmgNote).append("\n");
                                        } else {
                                            sb.append(" - ").append(entry.getKey()).append(" (Limit: ").append(entry.getValue()).append(")").append(dmgNote).append("\n");
                                        }
                                    }
                                    for (String disabled : VeinMinerConfig.get().disabledBlocks) {
                                        if (!VeinMinerConfig.get().blockLimits.containsKey(disabled)) {
                                            sb.append(" - ").append(disabled).append(" (DISABLED)\n");
                                        }
                                    }
                                }
                                context.getSource().sendSuccess(() -> Component.literal(sb.toString()), false);
                                return 1;
                            })
                    )
            );
        });
    }

    private static int setActivationMode(CommandSourceStack src, VeinMinerConfig.ActivationMode mode) {
        VeinMinerConfig.get().activationMode = mode;
        VeinMinerConfig.get().save();
        broadcastConfig(src.getServer());
        src.sendSuccess(() -> Component.literal("VeinMiner activationMode set to " + mode.name()), false);
        return 1;
    }
}
