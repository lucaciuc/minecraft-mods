package com.lucaciuc.instantfarms;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.dispenser.BlockSource;
import net.minecraft.core.dispenser.DispenseBehavior;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.Container;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.DirectionalPlaceContext;
import net.minecraft.world.level.block.DispenserBlock;

import java.util.List;

/**
 * Lets the dispensers of a nether wart or cocoa farm replant. Each of them holds one marker item that is never
 * used up. When the dispenser fires, one normal item from the farm's chest is planted. Outside a farm the marker
 * does nothing, and normal dispensers and items are not touched.
 */
public final class ReplantBehavior implements DispenseBehavior {
    public static final ReplantBehavior INSTANCE = new ReplantBehavior();
    public static final MapCodec<ReplantBehavior> CODEC = MapCodec.unit(INSTANCE);

    private ReplantBehavior() {
    }

    static void register() {
        Registry.register(BuiltInRegistries.DISPENSE_BEHAVIOR_TYPE,
                Identifier.fromNamespaceAndPath(InstantFarmsMod.MOD_ID, "replant_from_farm_chest"), CODEC);
    }

    static ItemStack marker(Item item) {
        ItemStack stack = new ItemStack(item);
        stack.set(DataComponents.DISPENSE_BEHAVIOR, Holder.direct(List.<DispenseBehavior>of(INSTANCE)));
        stack.set(DataComponents.MAX_STACK_SIZE, 1);
        return stack;
    }

    static boolean isMarker(ItemStack stack) {
        Holder<List<DispenseBehavior>> behaviors = stack.get(DataComponents.DISPENSE_BEHAVIOR);
        return behaviors != null && behaviors.value().contains(INSTANCE);
    }

    @Override
    public DispenseResult execute(BlockSource source, ItemStack marker) {
        BlockPos store = FarmChunkManager.storeFor(source.level(), source.pos());
        if (store == null || !(source.level().getBlockEntity(store) instanceof Container chest)) {
            return DispenseResult.stoppingFailure();
        }
        Direction facing = source.state().getValue(DispenserBlock.FACING);
        BlockPos target = source.pos().relative(facing);
        if (!source.level().getBlockState(target).isAir()) return DispenseResult.stoppingFailure();
        for (int slot = 0; slot < chest.getContainerSize(); slot++) {
            ItemStack stock = chest.getItem(slot);
            if (!stock.is(marker.getItem()) || !(stock.getItem() instanceof BlockItem plant)) continue;
            var place = new DirectionalPlaceContext(source.level(), target, facing, stock.copyWithCount(1), Direction.UP);
            if (!plant.place(place).consumesAction()) return DispenseResult.stoppingFailure();
            chest.removeItem(slot, 1);
            chest.setChanged();
            return DispenseResult.success(marker);
        }
        return DispenseResult.stoppingFailure();
    }

    @Override
    public MapCodec<ReplantBehavior> codec() {
        return CODEC;
    }
}
