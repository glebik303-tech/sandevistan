package com.sandevistan;

import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.damage.DamageSource;
import net.minecraft.entity.decoration.ArmorStandEntity;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.entity.mob.HostileEntity;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.particle.DustParticleEffect;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import org.joml.Vector3f;

import java.util.*;

public final class Abilities {
    public static final int MAX_KILLS = 5;
    /** Перезарядки способностей 1-4 в тиках (20 тиков = 1 сек). */
    public static final int[] COOLDOWN = {500, 160, 240, 400};
    public static final int ULT_DURATION = 160; // 8 секунд

    /** true, пока ультимейт добивает цели: эти убийства не пополняют шкалу. */
    public static boolean suppressKills = false;

    private static final DustParticleEffect YELLOW = new DustParticleEffect(new Vector3f(1f, 0.85f, 0.1f), 1.4f);
    private static final Map<UUID, long[]> CD = new HashMap<>();
    private static final Map<UUID, Ult> ULTS = new HashMap<>();

    private static class Ult {
        long end;
        ServerWorld world;
        List<UUID> targets = new ArrayList<>();
    }

    private Abilities() {}

    // ---------------------------------------------------------------- использование

    public static void use(ServerPlayerEntity player, int id) {
        if (id < 0 || id > 4 || !player.isAlive() || player.isSpectator()) return;
        MinecraftServer server = player.getServer();
        SandeState st = SandeState.get(server);
        SandeState.P p = st.of(player.getUuid());

        if (!p.installed) {
            player.sendMessage(Text.translatable("msg.sandevistan.not_installed"), true);
            return;
        }
        ServerWorld w = player.getServerWorld();
        long now = server.getTicks();

        if (id == 4) { // УЛЬТИМЕЙТ
            if (ULTS.containsKey(player.getUuid())) return;
            if (p.kills < MAX_KILLS) {
                player.sendMessage(Text.translatable("msg.sandevistan.ult_locked"), true);
                return;
            }
            p.kills = 0; // блокируется обратно, пока не будет ещё 5 убийств
            st.markDirty();
            ultimate(player, w, now);
            return;
        }

        long[] cd = CD.computeIfAbsent(player.getUuid(), k -> new long[4]);
        if (cd[id] > now) {
            player.sendMessage(Text.translatable("msg.sandevistan.cooldown", (cd[id] - now + 19) / 20), true);
            return;
        }
        boolean ok = switch (id) {
            case 0 -> timeDilation(player, w);
            case 1 -> dash(player, w);
            case 2 -> phantomStrike(player, w);
            default -> barrier(player, w);
        };
        if (ok) cd[id] = now + COOLDOWN[id];
    }

    // ---------------------------------------------------------------- способности

    /** 1. Замедление времени: ты быстр, все вокруг почти стоят. */
    private static boolean timeDilation(ServerPlayerEntity player, ServerWorld w) {
        player.addStatusEffect(new StatusEffectInstance(StatusEffects.SPEED, 160, 4));
        player.addStatusEffect(new StatusEffectInstance(StatusEffects.HASTE, 160, 2));
        player.addStatusEffect(new StatusEffectInstance(StatusEffects.JUMP_BOOST, 160, 1));
        for (LivingEntity e : near(w, player, 12)) {
            e.addStatusEffect(new StatusEffectInstance(StatusEffects.SLOWNESS, 160, 5));
        }
        w.playSound(null, player.getBlockPos(), SoundEvents.BLOCK_BEACON_ACTIVATE, SoundCategory.PLAYERS, 1f, 0.5f);
        w.spawnParticles(YELLOW, player.getX(), player.getY() + 1, player.getZ(), 40, 0.6, 0.8, 0.6, 0.02);
        return true;
    }

    /** 2. Остаточный образ: рывок вперёд, оставляя за собой урон и след. */
    private static boolean dash(ServerPlayerEntity player, ServerWorld w) {
        Vec3d dir = player.getRotationVec(1f).normalize();
        Vec3d start = player.getPos();
        Set<LivingEntity> hit = new HashSet<>();
        for (int i = 0; i < 9; i++) {
            Vec3d pt = start.add(dir.multiply(i));
            w.spawnParticles(YELLOW, pt.x, pt.y + 1, pt.z, 10, 0.2, 0.5, 0.2, 0);
            w.spawnParticles(ParticleTypes.ELECTRIC_SPARK, pt.x, pt.y + 1, pt.z, 3, 0.2, 0.4, 0.2, 0.1);
            Box box = new Box(pt, pt).expand(1.3);
            for (LivingEntity e : w.getEntitiesByClass(LivingEntity.class, box,
                    x -> x != player && x.isAlive() && !(x instanceof ArmorStandEntity))) {
                if (hit.add(e)) e.damage(w.getDamageSources().playerAttack(player), 8f);
            }
        }
        player.setVelocity(dir.multiply(2.8));
        player.velocityModified = true;
        player.fallDistance = 0;
        w.playSound(null, player.getBlockPos(), SoundEvents.ENTITY_PHANTOM_FLAP, SoundCategory.PLAYERS, 1.2f, 1.6f);
        return true;
    }

    /** 3. Призрачный удар: телепорт за спину ближайшего врага и мощный удар. */
    private static boolean phantomStrike(ServerPlayerEntity player, ServerWorld w) {
        LivingEntity target = near(w, player, 20).stream()
                .filter(e -> e instanceof HostileEntity || e instanceof PlayerEntity)
                .min(Comparator.comparingDouble(e -> e.squaredDistanceTo(player)))
                .orElse(null);
        if (target == null) {
            player.sendMessage(Text.translatable("msg.sandevistan.no_target"), true);
            return false;
        }
        w.spawnParticles(YELLOW, player.getX(), player.getY() + 1, player.getZ(), 25, 0.3, 0.6, 0.3, 0.02);

        Vec3d back = target.getPos().subtract(target.getRotationVec(1f).multiply(1.5, 0, 1.5));
        BlockPos bp = BlockPos.ofFloored(back.x, target.getY(), back.z);
        if (!w.getBlockState(bp).isAir() || !w.getBlockState(bp.up()).isAir()) back = target.getPos();

        double dx = target.getX() - back.x, dz = target.getZ() - back.z;
        float yaw = (float) (MathHelper.atan2(dz, dx) * 57.29578) - 90f;
        player.teleport(w, back.x, target.getY(), back.z, yaw, 0f);

        target.damage(w.getDamageSources().playerAttack(player), 12f);
        w.spawnParticles(ParticleTypes.CRIT, target.getX(), target.getY() + 1, target.getZ(), 30, 0.4, 0.6, 0.4, 0.3);
        w.spawnParticles(YELLOW, back.x, target.getY() + 1, back.z, 25, 0.3, 0.6, 0.3, 0.02);
        w.playSound(null, player.getBlockPos(), SoundEvents.ENTITY_PLAYER_ATTACK_SWEEP, SoundCategory.PLAYERS, 1.5f, 0.7f);
        return true;
    }

    /** 4. Кинетический барьер: защита + ударная волна, отбрасывающая врагов. */
    private static boolean barrier(ServerPlayerEntity player, ServerWorld w) {
        player.addStatusEffect(new StatusEffectInstance(StatusEffects.RESISTANCE, 120, 2));
        player.addStatusEffect(new StatusEffectInstance(StatusEffects.ABSORPTION, 120, 3));
        for (LivingEntity e : near(w, player, 5)) {
            Vec3d d = e.getPos().subtract(player.getPos()).multiply(1, 0, 1).normalize();
            e.addVelocity(d.x * 1.6, 0.5, d.z * 1.6);
            e.velocityModified = true;
            e.damage(w.getDamageSources().playerAttack(player), 4f);
        }
        for (int i = 0; i < 36; i++) {
            double a = i * Math.PI / 18;
            w.spawnParticles(YELLOW, player.getX() + Math.cos(a) * 4, player.getY() + 0.3, player.getZ() + Math.sin(a) * 4,
                    2, 0.1, 0.1, 0.1, 0);
        }
        w.playSound(null, player.getBlockPos(), SoundEvents.ENTITY_GENERIC_EXPLODE, SoundCategory.PLAYERS, 0.8f, 1.4f);
        return true;
    }

    /** 5. УЛЬТИМЕЙТ «Лунный предел»: время почти останавливается, потом всё накопленное бьёт разом. */
    private static void ultimate(ServerPlayerEntity player, ServerWorld w, long now) {
        Ult u = new Ult();
        u.world = w;
        u.end = now + ULT_DURATION;

        player.addStatusEffect(new StatusEffectInstance(StatusEffects.SPEED, ULT_DURATION, 5));
        player.addStatusEffect(new StatusEffectInstance(StatusEffects.STRENGTH, ULT_DURATION, 2));
        player.addStatusEffect(new StatusEffectInstance(StatusEffects.RESISTANCE, ULT_DURATION, 1));
        player.addStatusEffect(new StatusEffectInstance(StatusEffects.REGENERATION, ULT_DURATION, 1));

        for (LivingEntity e : near(w, player, 24)) {
            u.targets.add(e.getUuid());
            if (e instanceof MobEntity m) m.setAiDisabled(true);
            e.addStatusEffect(new StatusEffectInstance(StatusEffects.SLOWNESS, ULT_DURATION + 10, 10));
            if (e instanceof PlayerEntity) {
                e.addStatusEffect(new StatusEffectInstance(StatusEffects.MINING_FATIGUE, ULT_DURATION, 5));
            }
        }
        ULTS.put(player.getUuid(), u);

        w.playSound(null, player.getBlockPos(), SoundEvents.ENTITY_LIGHTNING_BOLT_THUNDER, SoundCategory.PLAYERS, 2f, 0.5f);
        w.playSound(null, player.getBlockPos(), SoundEvents.BLOCK_BEACON_POWER_SELECT, SoundCategory.PLAYERS, 2f, 0.5f);
        w.spawnParticles(ParticleTypes.FLASH, player.getX(), player.getY() + 1, player.getZ(), 1, 0, 0, 0, 0);
    }

    private static void finishUlt(MinecraftServer server, UUID id, Ult u) {
        ServerPlayerEntity pl = server.getPlayerManager().getPlayer(id);
        DamageSource src = (pl != null && pl.isAlive())
                ? u.world.getDamageSources().playerAttack(pl)
                : u.world.getDamageSources().magic();

        suppressKills = true; // добивание ультом не должно сразу заряжать следующий
        try {
            for (UUID t : u.targets) {
                Entity e = u.world.getEntity(t);
                if (e instanceof LivingEntity le) {
                    if (le instanceof MobEntity m) m.setAiDisabled(false);
                    if (le.isAlive()) {
                        le.removeStatusEffect(StatusEffects.SLOWNESS);
                        u.world.spawnParticles(ParticleTypes.EXPLOSION, le.getX(), le.getY() + 1, le.getZ(), 1, 0, 0, 0, 0);
                        u.world.spawnParticles(YELLOW, le.getX(), le.getY() + 1, le.getZ(), 30, 0.4, 0.6, 0.4, 0.2);
                        le.damage(src, 25f); // «время догоняет»
                    }
                }
            }
        } finally {
            suppressKills = false;
        }

        if (pl != null && pl.isAlive()) { // откат: перегрузка киберимплантов
            pl.addStatusEffect(new StatusEffectInstance(StatusEffects.NAUSEA, 120, 0));
            pl.addStatusEffect(new StatusEffectInstance(StatusEffects.WEAKNESS, 200, 1));
            pl.addStatusEffect(new StatusEffectInstance(StatusEffects.SLOWNESS, 60, 1));
            u.world.playSound(null, pl.getBlockPos(), SoundEvents.ENTITY_GENERIC_EXPLODE, SoundCategory.PLAYERS, 2f, 0.6f);
        }
    }

    // ---------------------------------------------------------------- тик / синхронизация

    public static void tick(MinecraftServer server) {
        long now = server.getTicks();

        if (!ULTS.isEmpty()) {
            for (Map.Entry<UUID, Ult> en : new ArrayList<>(ULTS.entrySet())) {
                Ult u = en.getValue();
                ServerPlayerEntity pl = server.getPlayerManager().getPlayer(en.getKey());
                if (pl != null && now % 2 == 0) {
                    pl.getServerWorld().spawnParticles(YELLOW, pl.getX(), pl.getY() + 1, pl.getZ(), 6, 0.3, 0.6, 0.3, 0.01);
                }
                if (now >= u.end) {
                    ULTS.remove(en.getKey());
                    finishUlt(server, en.getKey(), u);
                }
            }
        }

        if (now % 4 == 0) {
            SandeState st = SandeState.get(server);
            for (ServerPlayerEntity pl : server.getPlayerManager().getPlayerList()) {
                SandeState.P p = st.of(pl.getUuid());
                PacketByteBuf b = PacketByteBufs.create();
                b.writeBoolean(p.installed);
                b.writeInt(p.kills);
                long[] cd = CD.get(pl.getUuid());
                for (int i = 0; i < 4; i++) b.writeInt(cd == null ? 0 : (int) Math.max(0, cd[i] - now));
                Ult u = ULTS.get(pl.getUuid());
                b.writeInt(u == null ? 0 : (int) Math.max(0, u.end - now));
                ServerPlayNetworking.send(pl, SandevistanMod.SYNC_PACKET, b);
            }
        }
    }

    /** При остановке сервера возвращаем мобам ИИ, чтобы они не остались «замороженными» навсегда. */
    public static void shutdown(MinecraftServer server) {
        for (Ult u : ULTS.values()) {
            for (UUID t : u.targets) {
                Entity e = u.world.getEntity(t);
                if (e instanceof MobEntity m) m.setAiDisabled(false);
            }
        }
        ULTS.clear();
    }

    private static List<LivingEntity> near(ServerWorld w, Entity self, double r) {
        return w.getEntitiesByClass(LivingEntity.class, self.getBoundingBox().expand(r),
                e -> e != self && e.isAlive() && !(e instanceof ArmorStandEntity)
                        && !(e instanceof PlayerEntity pl && pl.isSpectator()));
    }
}
