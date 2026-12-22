package com.lucaciuc.bulkoresmelter.mixin;

import com.lucaciuc.bulkoresmelter.BulkOreSmelterHelper;
import com.lucaciuc.bulkoresmelter.FurnaceClusterAccess;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.AbstractFurnaceMenu;
import net.minecraft.world.inventory.ContainerData;
import net.minecraft.world.inventory.DataSlot;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.inventory.RecipeBookType;
import net.minecraft.world.inventory.SmokerMenu;
import net.minecraft.world.item.crafting.RecipePropertySet;
import net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(AbstractFurnaceMenu.class)
public abstract class AbstractFurnaceMenuMixin extends AbstractContainerMenu implements FurnaceClusterAccess {
    @Shadow
    @Final
    private Container container;

    @Unique
    private Player bosOwnerPlayer;
    @Unique
    private boolean bosGroupEnabled = true;
    @Unique
    private int bosClusterSize = 1;

    protected AbstractFurnaceMenuMixin(MenuType<?> menuType, int containerId) {
        super(menuType, containerId);
    }

    @Inject(
            method = "<init>(Lnet/minecraft/world/inventory/MenuType;Lnet/minecraft/resources/ResourceKey;Lnet/minecraft/world/inventory/RecipeBookType;ILnet/minecraft/world/entity/player/Inventory;Lnet/minecraft/world/Container;Lnet/minecraft/world/inventory/ContainerData;)V",
            at = @At("TAIL")
    )
    private void bulkoresmelter$initClusterSync(
            MenuType<?> menuType,
            ResourceKey<RecipePropertySet> propertySetKey,
            RecipeBookType recipeBookType,
            int containerId,
            Inventory inventory,
            Container container,
            ContainerData data,
            CallbackInfo ci
    ) {
        this.bosOwnerPlayer = inventory.player;
        if ((Object) this instanceof SmokerMenu) {
            return;
        }
        if (!inventory.player.level().isClientSide()) {
            this.bosGroupEnabled = BulkOreSmelterHelper.isGroupEnabled(inventory.player);
            this.bulkoresmelter$refreshClusterSize();
        }
        this.addDataSlot(new DataSlot() {
            @Override
            public int get() {
                return bosGroupEnabled ? 1 : 0;
            }

            @Override
            public void set(int value) {
                bosGroupEnabled = value != 0;
            }
        });
        this.addDataSlot(new DataSlot() {
            @Override
            public int get() {
                return bosClusterSize;
            }

            @Override
            public void set(int value) {
                bosClusterSize = value;
            }
        });
    }

    @Override
    public boolean clickMenuButton(Player player, int id) {
        if (!((Object) this instanceof SmokerMenu) && id == FurnaceClusterAccess.BUTTON_TOGGLE_GROUP) {
            if (!player.level().isClientSide()) {
                this.bosGroupEnabled = BulkOreSmelterHelper.toggleGroupEnabled(player);
                this.bulkoresmelter$refreshClusterSize();
                this.broadcastChanges();
            }
            return true;
        }
        return super.clickMenuButton(player, id);
    }

    @Override
    public boolean bulkoresmelter$isGroupEnabled() {
        return this.bosGroupEnabled;
    }

    @Override
    public int bulkoresmelter$getClusterSize() {
        return this.bosClusterSize;
    }

    @Override
    public Container bulkoresmelter$getFurnaceContainer() {
        return this.container;
    }

    @Override
    public Player bulkoresmelter$getOwnerPlayer() {
        return this.bosOwnerPlayer;
    }

    @Override
    public void bulkoresmelter$refreshClusterSize() {
        if (this.container instanceof AbstractFurnaceBlockEntity furnace
                && BulkOreSmelterHelper.isClusterFurnace(furnace)
                && furnace.getLevel() instanceof ServerLevel level) {
            this.bosClusterSize = BulkOreSmelterHelper.findCluster(level, furnace).size();
        } else {
            this.bosClusterSize = 1;
        }
    }
}
