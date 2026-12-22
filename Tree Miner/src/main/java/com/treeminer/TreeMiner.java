package com.treeminer;

import com.treeminer.network.ConfigPayload;
import com.treeminer.network.SaveConfigPayload;
import com.treeminer.network.TreeActivationPayload;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.CommonLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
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

public class TreeMiner implements ModInitializer {
    private static void broadcastConfig(MinecraftServer server) {
        if (server == null) return;
        String json = TreeMinerConfig.get().toNetworkJson();
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            ServerPlayNetworking.send(p, new ConfigPayload(json));
        }
    }

    @Override
    public void onInitialize() {
        TreeMinerConfig.get().populateDefaults();

        PlayerBlockBreakEvents.BEFORE.register(TreeMiningLogic::onBlockBreak);
        CommonLifecycleEvents.TAGS_LOADED.register((registries, client) -> TreeMiningLogic.invalidateAllCaches());
        ServerTickEvents.END_SERVER_TICK.register(server -> TreeMiningLogic.tickBatchJobs());
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> TreeMiningLogic.clearActiveJobs());

        PayloadTypeRegistry.clientboundPlay().register(ConfigPayload.TYPE, ConfigPayload.STREAM_CODEC);
        PayloadTypeRegistry.serverboundPlay().register(SaveConfigPayload.TYPE, SaveConfigPayload.STREAM_CODEC);
        PayloadTypeRegistry.serverboundPlay().register(TreeActivationPayload.TYPE, TreeActivationPayload.STREAM_CODEC);

        ServerPlayNetworking.registerGlobalReceiver(TreeActivationPayload.TYPE, (payload, context) -> {
            TreeMiningLogic.setPlayerCustomKeyActive(context.player().getUUID(), payload.active());
        });

        ServerPlayNetworking.registerGlobalReceiver(SaveConfigPayload.TYPE, (payload, context) -> {
            if (context.server().isSingleplayer() || Commands.hasPermission(new PermissionCheck.Require(Permissions.COMMANDS_GAMEMASTER)).test(context.player().createCommandSourceStack())) {
                TreeMinerConfig.get().loadFromJson(payload.json());
                broadcastConfig(context.server());
            } else {
                context.player().sendSystemMessage(Component.literal("§cYou need operator permissions to edit TreeMiner config!"));
            }
        });

        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
            sender.sendPacket(new ConfigPayload(TreeMinerConfig.get().toNetworkJson()));
        });
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
            TreeMiningLogic.clearPlayerState(handler.player.getUUID());
        });

        CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) -> {
            dispatcher.register(Commands.literal("treeminer")
                    .requires(Commands.hasPermission(new PermissionCheck.Require(Permissions.COMMANDS_GAMEMASTER)))
                    .then(Commands.literal("add")
                            .then(Commands.literal("block")
                                    .then(Commands.argument("block", BlockStateArgument.block())
                                            .then(Commands.argument("limit", IntegerArgument.integer(TreeMinerConfig.MIN_LIMIT, TreeMinerConfig.MAX_LIMIT))
                                                    .executes(context -> {
                                                        Block block = BlockStateArgument.getBlock(context, "block").getState().getBlock();
                                                        int limit = IntegerArgument.getInteger(context, "limit");
                                                        String blockId = BuiltInRegistries.BLOCK.getKey(block).toString();

                                                        TreeMinerConfig.get().blockLimits.put(blockId, limit);
                                                        TreeMinerConfig.get().disabledBlocks.remove(blockId);
                                                        TreeMinerConfig.get().save();
                                                        broadcastConfig(context.getSource().getServer());

                                                        context.getSource().sendSuccess(() -> Component.literal("Added " + blockId + " to TreeMiner with limit " + limit), false);
                                                        return 1;
                                                    })
                                            )
                                    )
                            )
                    )
                    .then(Commands.literal("remove")
                            .then(Commands.literal("block")
                                    .then(Commands.argument("block", BlockStateArgument.block())
                                            .executes(context -> {
                                                Block block = BlockStateArgument.getBlock(context, "block").getState().getBlock();
                                                String blockId = BuiltInRegistries.BLOCK.getKey(block).toString();

                                                if (!TreeMinerConfig.get().disabledBlocks.contains(blockId)) {
                                                    TreeMinerConfig.get().disabledBlocks.add(blockId);
                                                }
                                                TreeMinerConfig.get().blockLimits.remove(blockId);
                                                TreeMinerConfig.get().setBlockDamagePerBlockOverride(blockId, null);
                                                TreeMinerConfig.get().save();
                                                broadcastConfig(context.getSource().getServer());

                                                context.getSource().sendSuccess(() -> Component.literal("Disabled/Removed " + blockId + " from TreeMiner"), false);
                                                return 1;
                                            })
                                    )
                            )
                    )
                    .then(Commands.literal("update")
                            .then(Commands.literal("all")
                                    .then(Commands.argument("limit", IntegerArgument.integer(TreeMinerConfig.MIN_LIMIT, TreeMinerConfig.MAX_LIMIT))
                                            .executes(context -> {
                                                int limit = IntegerArgument.getInteger(context, "limit");
                                                for (String blockId : TreeMinerConfig.get().blockLimits.keySet()) {
                                                    TreeMinerConfig.get().blockLimits.put(blockId, limit);
                                                }
                                                TreeMinerConfig.get().save();
                                                broadcastConfig(context.getSource().getServer());

                                                context.getSource().sendSuccess(() -> Component.literal("Updated all blocks limit to " + limit), false);
                                                return 1;
                                            })
                                    )
                            )
                            .then(Commands.literal("block")
                                    .then(Commands.argument("block", BlockStateArgument.block())
                                            .then(Commands.argument("limit", IntegerArgument.integer(TreeMinerConfig.MIN_LIMIT, TreeMinerConfig.MAX_LIMIT))
                                                    .executes(context -> {
                                                        Block block = BlockStateArgument.getBlock(context, "block").getState().getBlock();
                                                        int limit = IntegerArgument.getInteger(context, "limit");
                                                        String blockId = BuiltInRegistries.BLOCK.getKey(block).toString();

                                                        TreeMinerConfig.get().blockLimits.put(blockId, limit);
                                                        TreeMinerConfig.get().disabledBlocks.remove(blockId);
                                                        TreeMinerConfig.get().save();
                                                        broadcastConfig(context.getSource().getServer());

                                                        context.getSource().sendSuccess(() -> Component.literal("Updated " + blockId + " limit to " + limit), false);
                                                        return 1;
                                                    })
                                            )
                                    )
                            )
                    )
                    .then(Commands.literal("globalLimit")
                            .then(Commands.argument("limit", IntegerArgument.integer(TreeMinerConfig.MIN_LIMIT, TreeMinerConfig.MAX_LIMIT))
                                    .executes(context -> {
                                        int limit = IntegerArgument.getInteger(context, "limit");
                                        TreeMinerConfig.get().maxTreeSize = limit;
                                        TreeMinerConfig.get().save();
                                        broadcastConfig(context.getSource().getServer());

                                        context.getSource().sendSuccess(() -> Component.literal("Global TreeMiner limit set to " + limit), false);
                                        return 1;
                                    })
                            )
                    )
                    .then(Commands.literal("damagePerBlock")
                            .then(Commands.argument("value", BooleanArgument.bool())
                                    .executes(context -> {
                                        boolean value = BooleanArgument.getBool(context, "value");
                                        TreeMinerConfig.get().damagePerBlock = value;
                                        TreeMinerConfig.get().save();
                                        broadcastConfig(context.getSource().getServer());

                                        context.getSource().sendSuccess(() -> Component.literal("TreeMiner global damagePerBlock set to " + value), false);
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
                                                        TreeMinerConfig.get().setBlockDamagePerBlockOverride(blockId, value);
                                                        TreeMinerConfig.get().save();
                                                        broadcastConfig(context.getSource().getServer());

                                                        context.getSource().sendSuccess(() -> Component.literal("TreeMiner damagePerBlock override for " + blockId + " set to " + value), false);
                                                        return 1;
                                                    })
                                            )
                                            .then(Commands.literal("default")
                                                    .executes(context -> {
                                                        Block block = BlockStateArgument.getBlock(context, "block").getState().getBlock();
                                                        String blockId = BuiltInRegistries.BLOCK.getKey(block).toString();
                                                        TreeMinerConfig.get().setBlockDamagePerBlockOverride(blockId, null);
                                                        TreeMinerConfig.get().save();
                                                        broadcastConfig(context.getSource().getServer());

                                                        context.getSource().sendSuccess(() -> Component.literal("TreeMiner damagePerBlock for " + blockId + " reset to global default"), false);
                                                        return 1;
                                                    })
                                            )
                                    )
                            )
                    )
                    .then(Commands.literal("safetyNet")
                            .then(Commands.argument("value", BooleanArgument.bool())
                                    .executes(context -> {
                                        boolean value = BooleanArgument.getBool(context, "value");
                                        TreeMinerConfig.get().preventToolBreak = value;
                                        TreeMinerConfig.get().save();
                                        broadcastConfig(context.getSource().getServer());

                                        context.getSource().sendSuccess(() -> Component.literal("TreeMiner preventToolBreak set to " + value), false);
                                        return 1;
                                    })
                            )
                    )
                    .then(Commands.literal("breakLeaves")
                            .then(Commands.argument("value", BooleanArgument.bool())
                                    .executes(context -> {
                                        boolean value = BooleanArgument.getBool(context, "value");
                                        TreeMinerConfig.get().breakLeaves = value;
                                        TreeMinerConfig.get().save();
                                        broadcastConfig(context.getSource().getServer());

                                        context.getSource().sendSuccess(() -> Component.literal("TreeMiner breakLeaves set to " + value), false);
                                        return 1;
                                    })
                            )
                    )
                    .then(Commands.literal("autoReplant")
                            .then(Commands.argument("value", BooleanArgument.bool())
                                    .executes(context -> {
                                        boolean value = BooleanArgument.getBool(context, "value");
                                        TreeMinerConfig.get().autoReplant = value;
                                        TreeMinerConfig.get().save();
                                        broadcastConfig(context.getSource().getServer());

                                        context.getSource().sendSuccess(() -> Component.literal("TreeMiner autoReplant set to " + value), false);
                                        return 1;
                                    })
                            )
                    )
                    .then(Commands.literal("separateTrees")
                            .then(Commands.argument("value", BooleanArgument.bool())
                                    .executes(context -> {
                                        boolean value = BooleanArgument.getBool(context, "value");
                                        TreeMinerConfig.get().separateTouchingTrees = value;
                                        TreeMinerConfig.get().save();
                                        broadcastConfig(context.getSource().getServer());

                                        context.getSource().sendSuccess(() -> Component.literal("TreeMiner separateTouchingTrees set to " + value), false);
                                        return 1;
                                    })
                            )
                    )
                    .then(Commands.literal("mangroveRoots")
                            .then(Commands.argument("value", BooleanArgument.bool())
                                    .executes(context -> {
                                        boolean value = BooleanArgument.getBool(context, "value");
                                        TreeMinerConfig.get().clearMangroveRoots = value;
                                        TreeMinerConfig.get().save();
                                        broadcastConfig(context.getSource().getServer());

                                        context.getSource().sendSuccess(() -> Component.literal("TreeMiner clearMangroveRoots set to " + value), false);
                                        return 1;
                                    })
                            )
                    )
                    .then(Commands.literal("hugeMushrooms")
                            .then(Commands.argument("value", BooleanArgument.bool())
                                    .executes(context -> {
                                        boolean value = BooleanArgument.getBool(context, "value");
                                        TreeMinerConfig.get().harvestHugeMushrooms = value;
                                        TreeMinerConfig.get().save();
                                        broadcastConfig(context.getSource().getServer());

                                        context.getSource().sendSuccess(() -> Component.literal("TreeMiner harvestHugeMushrooms set to " + value), false);
                                        return 1;
                                    })
                            )
                    )
                    .then(Commands.literal("chopMode")
                            .then(Commands.literal("instant")
                                    .executes(context -> {
                                        TreeMinerConfig.get().chopMode = TreeMinerConfig.CHOP_MODE_INSTANT;
                                        TreeMinerConfig.get().save();
                                        broadcastConfig(context.getSource().getServer());

                                        context.getSource().sendSuccess(() -> Component.literal("TreeMiner chopMode set to INSTANT"), false);
                                        return 1;
                                    })
                            )
                            .then(Commands.literal("top_down")
                                    .executes(context -> {
                                        TreeMinerConfig.get().chopMode = TreeMinerConfig.CHOP_MODE_TOP_DOWN;
                                        TreeMinerConfig.get().save();
                                        broadcastConfig(context.getSource().getServer());

                                        context.getSource().sendSuccess(() -> Component.literal("TreeMiner chopMode set to TOP_DOWN"), false);
                                        return 1;
                                    })
                            )
                    )
                    .then(Commands.literal("preview")
                            .then(Commands.argument("value", BooleanArgument.bool())
                                    .executes(context -> {
                                        boolean value = BooleanArgument.getBool(context, "value");
                                        TreeMinerConfig.get().showPreview = value;
                                        TreeMinerConfig.get().save();
                                        broadcastConfig(context.getSource().getServer());

                                        context.getSource().sendSuccess(() -> Component.literal("TreeMiner showPreview set to " + value), false);
                                        return 1;
                                    })
                            )
                    )
                    .then(Commands.literal("previewThroughBlocks")
                            .then(Commands.argument("value", BooleanArgument.bool())
                                    .executes(context -> {
                                        boolean value = BooleanArgument.getBool(context, "value");
                                        TreeMinerConfig.get().showPreviewThroughBlocks = value;
                                        TreeMinerConfig.get().save();
                                        broadcastConfig(context.getSource().getServer());

                                        context.getSource().sendSuccess(() -> Component.literal("TreeMiner showPreviewThroughBlocks set to " + value), false);
                                        return 1;
                                    })
                            )
                    )
                    .then(Commands.literal("activationMode")
                            .then(Commands.literal("sneak_enable").executes(context -> {
                                TreeMinerConfig.get().activationMode = TreeMinerConfig.ACTIVATION_SNEAK_ENABLE;
                                TreeMinerConfig.get().save();
                                broadcastConfig(context.getSource().getServer());
                                context.getSource().sendSuccess(() -> Component.literal("TreeMiner activationMode set to SNEAK_ENABLE"), false);
                                return 1;
                            }))
                            .then(Commands.literal("sneak_disable").executes(context -> {
                                TreeMinerConfig.get().activationMode = TreeMinerConfig.ACTIVATION_SNEAK_DISABLE;
                                TreeMinerConfig.get().save();
                                broadcastConfig(context.getSource().getServer());
                                context.getSource().sendSuccess(() -> Component.literal("TreeMiner activationMode set to SNEAK_DISABLE"), false);
                                return 1;
                            }))
                            .then(Commands.literal("always").executes(context -> {
                                TreeMinerConfig.get().activationMode = TreeMinerConfig.ACTIVATION_ALWAYS;
                                TreeMinerConfig.get().save();
                                broadcastConfig(context.getSource().getServer());
                                context.getSource().sendSuccess(() -> Component.literal("TreeMiner activationMode set to ALWAYS"), false);
                                return 1;
                            }))
                    )
                    .then(Commands.literal("stripSilkTouchOnLeaves")
                            .then(Commands.argument("value", BooleanArgument.bool())
                                    .executes(context -> {
                                        boolean value = BooleanArgument.getBool(context, "value");
                                        TreeMinerConfig.get().stripSilkTouchOnLeaves = value;
                                        TreeMinerConfig.get().save();
                                        broadcastConfig(context.getSource().getServer());
                                        context.getSource().sendSuccess(() -> Component.literal("TreeMiner stripSilkTouchOnLeaves set to " + value), false);
                                        return 1;
                                    })
                            )
                    )
                    .then(Commands.literal("cutAboveOnly")
                            .then(Commands.argument("value", BooleanArgument.bool())
                                    .executes(context -> {
                                        boolean value = BooleanArgument.getBool(context, "value");
                                        TreeMinerConfig.get().cutAboveOnly = value;
                                        TreeMinerConfig.get().save();
                                        broadcastConfig(context.getSource().getServer());
                                        context.getSource().sendSuccess(() -> Component.literal("TreeMiner cutAboveOnly (stump-preserving) set to " + value), false);
                                        return 1;
                                    })
                            )
                    )
                    .then(Commands.literal("claimCompat")
                            .then(Commands.argument("value", BooleanArgument.bool())
                                    .executes(context -> {
                                        boolean value = BooleanArgument.getBool(context, "value");
                                        TreeMinerConfig.get().fireBreakEventsPerBlock = value;
                                        TreeMinerConfig.get().save();
                                        broadcastConfig(context.getSource().getServer());
                                        context.getSource().sendSuccess(() -> Component.literal("TreeMiner fireBreakEventsPerBlock set to " + value), false);
                                        return 1;
                                    })
                            )
                    )
                    .then(Commands.literal("durabilityReserve")
                            .then(Commands.argument("value", IntegerArgument.integer(1, 64))
                                    .executes(context -> {
                                        int value = IntegerArgument.getInteger(context, "value");
                                        TreeMinerConfig.get().durabilityReserve = value;
                                        TreeMinerConfig.get().save();
                                        broadcastConfig(context.getSource().getServer());
                                        context.getSource().sendSuccess(() -> Component.literal("TreeMiner durabilityReserve set to " + value), false);
                                        return 1;
                                    })
                            )
                    )
                    .then(Commands.literal("durabilityReservePercent")
                            .then(Commands.argument("value", IntegerArgument.integer(0, 50))
                                    .executes(context -> {
                                        int value = IntegerArgument.getInteger(context, "value");
                                        TreeMinerConfig.get().durabilityReservePercent = value;
                                        TreeMinerConfig.get().save();
                                        broadcastConfig(context.getSource().getServer());
                                        context.getSource().sendSuccess(() -> Component.literal("TreeMiner durabilityReservePercent set to " + value + "%"), false);
                                        return 1;
                                    })
                            )
                    )
                    .then(Commands.literal("maxTickMillis")
                            .then(Commands.argument("value", IntegerArgument.integer(2, 25))
                                    .executes(context -> {
                                        int value = IntegerArgument.getInteger(context, "value");
                                        TreeMinerConfig.get().maxTickMillis = value;
                                        TreeMinerConfig.get().save();
                                        broadcastConfig(context.getSource().getServer());
                                        context.getSource().sendSuccess(() -> Component.literal("TreeMiner maxTickMillis TPS guard set to " + value + " ms"), false);
                                        return 1;
                                    })
                            )
                    )
                    .then(Commands.literal("list")
                            .executes(context -> {
                                StringBuilder sb = new StringBuilder();
                                sb.append("TreeMiner Blocks:\n");
                                if (TreeMinerConfig.get().blockLimits.isEmpty() && TreeMinerConfig.get().disabledBlocks.isEmpty()) {
                                    sb.append("No custom blocks configured (defaults apply).");
                                } else {
                                    for (Map.Entry<String, Integer> entry : TreeMinerConfig.get().blockLimits.entrySet()) {
                                        boolean isDisabled = TreeMinerConfig.get().disabledBlocks.contains(entry.getKey());
                                        Boolean dmgOverride = TreeMinerConfig.get().getBlockDamagePerBlockOverride(entry.getKey());
                                        String dmgNote = dmgOverride != null ? " [Dmg/Block: " + (dmgOverride ? "ON" : "OFF") + "]" : "";
                                        if (isDisabled) {
                                            sb.append(" - ").append(entry.getKey()).append(" (DISABLED) [Limit: ").append(entry.getValue()).append("]").append(dmgNote).append("\n");
                                        } else {
                                            sb.append(" - ").append(entry.getKey()).append(" (Limit: ").append(entry.getValue()).append(")").append(dmgNote).append("\n");
                                        }
                                    }
                                    for (String disabled : TreeMinerConfig.get().disabledBlocks) {
                                        if (!TreeMinerConfig.get().blockLimits.containsKey(disabled)) {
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
}
