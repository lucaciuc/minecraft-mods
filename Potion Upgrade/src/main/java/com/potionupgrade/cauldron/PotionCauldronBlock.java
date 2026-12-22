package com.potionupgrade.cauldron;

import com.potionupgrade.PotionUpgrades;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.cauldron.CauldronInteraction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.particles.ColorParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemUtils;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.AbstractCauldronBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.LayeredCauldronBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.phys.BlockHitResult;
import org.jspecify.annotations.Nullable;

/**
 * Alchemical Cauldron supporting:
 * <ul>
 *   <li>Amethyst-attuned full water cauldrons: pour 1 potion in -> fills all 3 levels (1 -> 3 cloning).</li>
 *   <li>In-place Amethyst refilling: use an Amethyst Shard on a partially drained potion cauldron to refill to 3 doses.</li>
 *   <li>Scooping exact cloned bottles (normal, Splash, Lingering, Ominous, Level X, custom names).</li>
 *   <li>Batch Splash (Gunpowder) &amp; Lingering (Dragon's Breath) conversion of all stored doses.</li>
 *   <li>Bedrock-style arrow tipping (up to 16 arrows per cauldron level).</li>
 * </ul>
 */
public class PotionCauldronBlock extends AbstractCauldronBlock implements EntityBlock {
    public static final IntegerProperty LEVEL = LayeredCauldronBlock.LEVEL;
    public static final BooleanProperty ATTUNED = BooleanProperty.create("attuned");

    private static final int ARROWS_PER_LEVEL = 16;

    public PotionCauldronBlock(BlockBehaviour.Properties properties) {
        super(properties, new CauldronInteraction.Dispatcher());
        this.registerDefaultState(this.stateDefinition.any()
                .setValue(LEVEL, 1)
                .setValue(ATTUNED, false));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(LEVEL, ATTUNED);
    }

    @Override
    @Nullable
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new PotionCauldronBlockEntity(pos, state);
    }

    @Override
    public boolean isFull(BlockState state) {
        return state.getValue(LEVEL) == LayeredCauldronBlock.MAX_FILL_LEVEL;
    }

    @Override
    protected double getContentHeight(BlockState state) {
        return (6.0 + state.getValue(LEVEL) * 3.0) / 16.0;
    }

    @Override
    protected int getAnalogOutputSignal(BlockState state, Level level, BlockPos pos, Direction direction) {
        return state.getValue(LEVEL);
    }

    @Override
    protected boolean canReceiveStalactiteDrip(Fluid fluid) {
        return false;
    }

    @Override
    protected ItemStack getCloneItemStack(LevelReader level, BlockPos pos, BlockState state, boolean includeData) {
        return new ItemStack(Items.CAULDRON);
    }

    @Override
    public void animateTick(BlockState state, Level level, BlockPos pos, RandomSource random) {
        if (random.nextInt(3) != 0) return;

        int color = PotionCauldronBlockEntity.AMETHYST_ATTUNED_COLOR;
        if (!state.getValue(ATTUNED) && level.getBlockEntity(pos) instanceof PotionCauldronBlockEntity be) {
            color = be.getLiquidColor();
        }

        double x = pos.getX() + 0.25 + random.nextDouble() * 0.5;
        double y = pos.getY() + this.getContentHeight(state) + 0.05;
        double z = pos.getZ() + 0.25 + random.nextDouble() * 0.5;

        level.addParticle(ColorParticleOption.create(ParticleTypes.ENTITY_EFFECT, color), x, y, z, 0.0, 0.04, 0.0);
        if (state.getValue(ATTUNED) && random.nextInt(3) == 0) {
            level.addParticle(ParticleTypes.WITCH, x, y, z, 0.0, 0.03, 0.0);
        }
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (!level.isClientSide()) {
            if (state.getValue(ATTUNED)) {
                player.sendOverlayMessage(Component.translatable("message.potionupgrade.cauldron.attuned_hint"));
            } else if (level.getBlockEntity(pos) instanceof PotionCauldronBlockEntity be && !be.getPotion().isEmpty()) {
                player.sendOverlayMessage(Component.translatable(
                        "message.potionupgrade.cauldron.inspect",
                        PotionUpgrades.describePotion(be.getPotion()),
                        state.getValue(LEVEL)
                ));
            }
        }
        return InteractionResult.SUCCESS;
    }

    @Override
    protected InteractionResult useItemOn(
            ItemStack stack,
            BlockState state,
            Level level,
            BlockPos pos,
            Player player,
            InteractionHand hand,
            BlockHitResult hit
    ) {
        if (stack.isEmpty()) {
            return InteractionResult.TRY_WITH_EMPTY_HAND;
        }

        boolean attuned = state.getValue(ATTUNED);
        int fillLevel = state.getValue(LEVEL);

        // --- ATTUNED WATER CAULDRON (waiting for 1 source potion -> fills all 3 levels) ---
        if (attuned) {
            if (PotionUpgrades.isClonablePotion(stack)) {
                if (!level.isClientSide()) {
                    ItemStack sourceCopy = stack.copyWithCount(1);
                    BlockState filledState = state.setValue(ATTUNED, false).setValue(LEVEL, LayeredCauldronBlock.MAX_FILL_LEVEL);
                    level.setBlock(pos, filledState, Block.UPDATE_ALL);
                    if (level.getBlockEntity(pos) instanceof PotionCauldronBlockEntity be) {
                        be.setPotion(sourceCopy);
                    }
                    player.setItemInHand(hand, ItemUtils.createFilledResult(stack, player, new ItemStack(Items.GLASS_BOTTLE)));
                    level.playSound(null, pos, SoundEvents.BOTTLE_EMPTY, SoundSource.BLOCKS, 1.0f, 1.0f);
                    level.playSound(null, pos, SoundEvents.BREWING_STAND_BREW, SoundSource.BLOCKS, 0.85f, 1.15f);
                    spawnBurst(level, pos, filledState, PotionUpgrades.getPotionLiquidColor(sourceCopy), true);
                    level.gameEvent(player, GameEvent.FLUID_PLACE, pos);
                    player.sendOverlayMessage(Component.translatable(
                            "message.potionupgrade.cauldron.diluted",
                            PotionUpgrades.describePotion(sourceCopy)
                    ));
                }
                return InteractionResult.SUCCESS;
            }
            if (stack.is(Items.AMETHYST_SHARD)) {
                if (!level.isClientSide()) {
                    player.sendOverlayMessage(Component.translatable("message.potionupgrade.cauldron.already_attuned"));
                }
                return InteractionResult.SUCCESS;
            }
            return InteractionResult.PASS;
        }

        // --- FILLED POTION CAULDRON ---
        PotionCauldronBlockEntity be = level.getBlockEntity(pos) instanceof PotionCauldronBlockEntity p ? p : null;
        ItemStack stored = be != null ? be.getPotion() : ItemStack.EMPTY;

        if (stored.isEmpty()) {
            if (!level.isClientSide()) {
                level.setBlockAndUpdate(pos, Blocks.CAULDRON.defaultBlockState());
            }
            return InteractionResult.SUCCESS;
        }

        // 1. Scoop a cloned bottle with an empty Glass Bottle
        if (stack.is(Items.GLASS_BOTTLE)) {
            if (!level.isClientSide()) {
                ItemStack clone = stored.copyWithCount(1);
                player.setItemInHand(hand, ItemUtils.createFilledResult(stack, player, clone));
                lowerFill(state, level, pos, player);
                level.playSound(null, pos, SoundEvents.BOTTLE_FILL, SoundSource.BLOCKS, 1.0f, 1.0f);
                level.gameEvent(player, GameEvent.FLUID_PICKUP, pos);
            }
            return InteractionResult.SUCCESS;
        }

        // 2. Refill partially drained cauldron back to 3/3 doses with 1 Amethyst Shard
        if (stack.is(Items.AMETHYST_SHARD)) {
            if (!level.isClientSide()) {
                if (fillLevel < LayeredCauldronBlock.MAX_FILL_LEVEL) {
                    stack.consume(1, player);
                    BlockState fullState = state.setValue(LEVEL, LayeredCauldronBlock.MAX_FILL_LEVEL);
                    level.setBlock(pos, fullState, Block.UPDATE_ALL);
                    level.playSound(null, pos, SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.BLOCKS, 1.0f, 1.15f);
                    level.playSound(null, pos, SoundEvents.BREWING_STAND_BREW, SoundSource.BLOCKS, 0.7f, 1.2f);
                    spawnBurst(level, pos, fullState, be.getLiquidColor(), true);
                    level.gameEvent(player, GameEvent.FLUID_PLACE, pos);
                    player.sendOverlayMessage(Component.translatable(
                            "message.potionupgrade.cauldron.refilled",
                            PotionUpgrades.describePotion(stored)
                    ));
                } else {
                    player.sendOverlayMessage(Component.translatable("message.potionupgrade.cauldron.already_full"));
                }
            }
            return InteractionResult.SUCCESS;
        }

        // 3. Pouring a potion into a filled potion cauldron (stacks same potion; safely blocks mismatched potions)
        if (PotionUpgrades.isClonablePotion(stack)) {
            if (!level.isClientSide()) {
                if (PotionUpgrades.isSamePotion(stack, stored)) {
                    if (fillLevel < LayeredCauldronBlock.MAX_FILL_LEVEL) {
                        BlockState raised = state.setValue(LEVEL, fillLevel + 1);
                        level.setBlock(pos, raised, Block.UPDATE_ALL);
                        player.setItemInHand(hand, ItemUtils.createFilledResult(stack, player, new ItemStack(Items.GLASS_BOTTLE)));
                        level.playSound(null, pos, SoundEvents.BOTTLE_EMPTY, SoundSource.BLOCKS, 1.0f, 1.0f);
                        spawnBurst(level, pos, raised, be.getLiquidColor(), false);
                        level.gameEvent(player, GameEvent.FLUID_PLACE, pos);
                    } else {
                        player.sendOverlayMessage(Component.translatable("message.potionupgrade.cauldron.already_full"));
                    }
                } else {
                    player.sendOverlayMessage(Component.translatable(
                            "message.potionupgrade.cauldron.mismatch",
                            PotionUpgrades.describePotion(stored)
                    ));
                }
            }
            return InteractionResult.SUCCESS;
        }

        // 4. Batch-convert all stored normal doses to Splash Potion with Gunpowder
        if (stack.is(Items.GUNPOWDER) && stored.is(Items.POTION)) {
            if (!level.isClientSide()) {
                ItemStack splash = PotionUpgrades.convertForm(stored, Items.SPLASH_POTION);
                be.setPotion(splash);
                stack.consume(1, player);
                level.playSound(null, pos, SoundEvents.BREWING_STAND_BREW, SoundSource.BLOCKS, 1.0f, 1.0f);
                spawnBurst(level, pos, state, be.getLiquidColor(), true);
                player.sendOverlayMessage(Component.translatable(
                        "message.potionupgrade.cauldron.converted_splash",
                        PotionUpgrades.describePotion(splash)
                ));
            }
            return InteractionResult.SUCCESS;
        }

        // 5. Batch-convert all stored Splash doses to Lingering Potion with Dragon's Breath
        if (stack.is(Items.DRAGON_BREATH) && stored.is(Items.SPLASH_POTION)) {
            if (!level.isClientSide()) {
                ItemStack lingering = PotionUpgrades.convertForm(stored, Items.LINGERING_POTION);
                be.setPotion(lingering);
                player.setItemInHand(hand, ItemUtils.createFilledResult(stack, player, new ItemStack(Items.GLASS_BOTTLE)));
                level.playSound(null, pos, SoundEvents.BREWING_STAND_BREW, SoundSource.BLOCKS, 1.0f, 0.9f);
                level.playSound(null, pos, SoundEvents.BOTTLE_EMPTY, SoundSource.BLOCKS, 0.8f, 1.0f);
                spawnBurst(level, pos, state, be.getLiquidColor(), true);
                player.sendOverlayMessage(Component.translatable(
                        "message.potionupgrade.cauldron.converted_lingering",
                        PotionUpgrades.describePotion(lingering)
                ));
            }
            return InteractionResult.SUCCESS;
        }

        // 6. Tip arrows directly in the cauldron (Bedrock-style: up to 16 arrows per level)
        if (stack.is(Items.ARROW)) {
            PotionContents contents = stored.get(DataComponents.POTION_CONTENTS);
            if (contents != null && contents.hasEffects()) {
                if (!level.isClientSide()) {
                    int count = Math.min(stack.getCount(), ARROWS_PER_LEVEL);
                    ItemStack tipped = new ItemStack(Items.TIPPED_ARROW, count);
                    tipped.set(DataComponents.POTION_CONTENTS, contents);
                    if (!player.hasInfiniteMaterials()) {
                        stack.shrink(count);
                        lowerFill(state, level, pos, player);
                    }
                    if (!player.getInventory().add(tipped)) {
                        Block.popResource(level, pos, tipped);
                    }
                    level.playSound(null, pos, SoundEvents.GENERIC_SPLASH, SoundSource.BLOCKS, 0.8f, 1.2f);
                    spawnBurst(level, pos, state, be.getLiquidColor(), false);
                }
                return InteractionResult.SUCCESS;
            }
        }

        return InteractionResult.PASS;
    }

    private void lowerFill(BlockState state, Level level, BlockPos pos, Player player) {
        int next = state.getValue(LEVEL) - 1;
        BlockState nextState = next <= 0
                ? Blocks.CAULDRON.defaultBlockState()
                : state.setValue(LEVEL, next);
        level.setBlockAndUpdate(pos, nextState);
        level.gameEvent(GameEvent.BLOCK_CHANGE, pos, GameEvent.Context.of(player, nextState));
    }

    public static void spawnBurst(Level level, BlockPos pos, BlockState state, int argbColor, boolean sparkle) {
        if (!(level instanceof ServerLevel serverLevel)) return;
        double y = pos.getY() + 0.85;
        if (state.hasProperty(LEVEL)) {
            y = pos.getY() + (6.0 + state.getValue(LEVEL) * 3.0) / 16.0 + 0.08;
        }
        serverLevel.sendParticles(
                ColorParticleOption.create(ParticleTypes.ENTITY_EFFECT, argbColor),
                pos.getX() + 0.5, y, pos.getZ() + 0.5,
                14, 0.25, 0.08, 0.25, 0.04
        );
        if (sparkle) {
            serverLevel.sendParticles(
                    ParticleTypes.WITCH,
                    pos.getX() + 0.5, y, pos.getZ() + 0.5,
                    8, 0.25, 0.12, 0.25, 0.02
            );
        }
    }
}
