package com.sandevistan;

import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;
import net.minecraft.util.Hand;
import net.minecraft.util.TypedActionResult;
import net.minecraft.world.World;

public class SandevistanImplantItem extends Item {
    public SandevistanImplantItem(Settings settings) {
        super(settings);
    }

    @Override
    public TypedActionResult<ItemStack> use(World world, PlayerEntity user, Hand hand) {
        ItemStack stack = user.getStackInHand(hand);
        if (world.isClient) return TypedActionResult.success(stack);

        SandeState st = SandeState.get(world.getServer());
        SandeState.P p = st.of(user.getUuid());
        if (p.installed) {
            user.sendMessage(Text.translatable("msg.sandevistan.already"), true);
            return TypedActionResult.fail(stack);
        }
        p.installed = true;
        p.kills = 0;
        st.markDirty();
        if (!user.getAbilities().creativeMode) stack.decrement(1);

        user.sendMessage(Text.translatable("msg.sandevistan.installed"), true);
        world.playSound(null, user.getBlockPos(), SoundEvents.BLOCK_BEACON_ACTIVATE, SoundCategory.PLAYERS, 1f, 0.7f);
        return TypedActionResult.consume(stack);
    }
}
