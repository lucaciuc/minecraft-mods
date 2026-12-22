package com.tradepredictor.mixin;

import net.minecraft.resources.Identifier;
import net.minecraft.world.RandomSequence;
import net.minecraft.world.RandomSequences;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import java.util.Map;

@Mixin(RandomSequences.class)
public interface RandomSequencesAccessor {
    @Accessor("salt")
    int tradepredictor$getSalt();

    @Accessor("includeWorldSeed")
    boolean tradepredictor$getIncludeWorldSeed();

    @Accessor("includeSequenceId")
    boolean tradepredictor$getIncludeSequenceId();

    @Accessor("sequences")
    Map<Identifier, RandomSequence> tradepredictor$getSequences();
}
