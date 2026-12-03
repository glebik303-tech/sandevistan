package com.sandevistan;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.entity.event.v1.ServerEntityCombatEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.item.v1.FabricItemSettings;
import net.fabricmc.fabric.api.itemgroup.v1.ItemGroupEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.Item;
import net.minecraft.item.ItemGroups;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import net.minecraft.util.Rarity;

public class SandevistanMod implements ModInitializer {
    public static final String MOD_ID = "sandevistan";
    public static final Identifier ABILITY_PACKET = new Identifier(MOD_ID, "ability");
    public static final Identifier SYNC_PACKET = new Identifier(MOD_ID, "sync");

    public static final Item IMPLANT = new SandevistanImplantItem(
            new FabricItemSettings().maxCount(1).rarity(Rarity.EPIC));

    @Override
    public void onInitialize() {
        Registry.register(Registries.ITEM, new Identifier(MOD_ID, "sandevistan_implant"), IMPLANT);
        ItemGroupEvents.modifyEntriesEvent(ItemGroups.TOOLS).register(e -> e.add(IMPLANT));

        // Клиент нажал клавишу способности
        ServerPlayNetworking.registerGlobalReceiver(ABILITY_PACKET, (server, player, handler, buf, sender) -> {
            int id = buf.readInt();
            server.execute(() -> Abilities.use(player, id));
        });

        // Шкала убийств: мобы и игроки
        ServerEntityCombatEvents.AFTER_KILLED_OTHER_ENTITY.register((world, entity, killed) -> {
            if (Abilities.suppressKills) return;
            if (!(entity instanceof ServerPlayerEntity sp)) return;
            if (killed == sp) return;
            if (!(killed instanceof MobEntity || killed instanceof PlayerEntity)) return;

            SandeState st = SandeState.get(world.getServer());
            SandeState.P p = st.of(sp.getUuid());
            if (!p.installed || p.kills >= Abilities.MAX_KILLS) return;

            p.kills++;
            st.markDirty();
            if (p.kills >= Abilities.MAX_KILLS) {
                sp.sendMessage(Text.translatable("msg.sandevistan.ult_ready"), true);
                sp.getServerWorld().playSound(null, sp.getBlockPos(), SoundEvents.ENTITY_PLAYER_LEVELUP,
                        SoundCategory.PLAYERS, 1f, 0.6f);
            }
        });

        ServerTickEvents.END_SERVER_TICK.register(Abilities::tick);
        ServerLifecycleEvents.SERVER_STOPPING.register(Abilities::shutdown);
    }
}
