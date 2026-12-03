package com.sandevistan;

import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.NbtList;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.PersistentState;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Сохраняемые данные игроков: установлен ли имплант и сколько убийств в шкале. */
public class SandeState extends PersistentState {
    public static class P {
        public boolean installed;
        public int kills;
    }

    private final Map<UUID, P> map = new HashMap<>();

    public static SandeState get(MinecraftServer server) {
        return server.getOverworld().getPersistentStateManager()
                .getOrCreate(SandeState::read, SandeState::new, "sandevistan");
    }

    public P of(UUID id) {
        return map.computeIfAbsent(id, k -> new P());
    }

    private static SandeState read(NbtCompound nbt) {
        SandeState st = new SandeState();
        NbtList list = nbt.getList("players", NbtElement.COMPOUND_TYPE);
        for (int i = 0; i < list.size(); i++) {
            NbtCompound c = list.getCompound(i);
            P p = new P();
            p.installed = c.getBoolean("installed");
            p.kills = c.getInt("kills");
            st.map.put(c.getUuid("uuid"), p);
        }
        return st;
    }

    @Override
    public NbtCompound writeNbt(NbtCompound nbt) {
        NbtList list = new NbtList();
        map.forEach((id, p) -> {
            NbtCompound c = new NbtCompound();
            c.putUuid("uuid", id);
            c.putBoolean("installed", p.installed);
            c.putInt("kills", p.kills);
            list.add(c);
        });
        nbt.put("players", list);
        return nbt;
    }
}
