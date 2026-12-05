package dev.sakhno.regnum.nations.kingdom;

import com.mojang.authlib.GameProfile;
import dev.sakhno.regnum.nations.kingdom.WarfareData.Objective;
import dev.sakhno.regnum.nations.kingdom.WarfareData.ObjectiveRecord;
import dev.sakhno.regnum.nations.kingdom.WarfareData.State;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Cow;
import net.minecraft.world.entity.animal.horse.Horse;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.entity.npc.WanderingTrader;
import net.minecraft.world.entity.projectile.Arrow;
import net.minecraft.world.entity.projectile.ThrownPotion;
import net.minecraft.world.entity.vehicle.MinecartChest;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.HopperBlock;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.minecraft.world.phys.EntityHitResult;

public final class AlphaHardeningTests implements FabricGameTest {
    private static final AtomicInteger NEXT = new AtomicInteger(1);

    @GameTest(template = EMPTY_STRUCTURE, batch = "alpha_hardening")
    public void claimedEntitiesAreProtectedFromOutsidersAndIndirectDamage(GameTestHelper h) throws Exception {
        ServerLevel level = h.getLevel();
        KingdomSavedData data = KingdomService.get(level.getServer()).data();
        int id = NEXT.incrementAndGet();
        BlockPos claimEdge = new BlockPos(96_000 + id * 64 + 16, 100, 96_008);
        BlockPos wildernessEdge = claimEdge.west();
        level.getChunkAt(claimEdge);
        level.getChunkAt(wildernessEdge);

        ServerPlayer owner = mockPlayer(level, "Owner" + id);
        ServerPlayer citizen = mockPlayer(level, "Citizen" + id);
        ServerPlayer outsider = mockPlayer(level, "Outsider" + id);

        Kingdom kingdom = new Kingdom(UUID.randomUUID(), new KingdomName("EntityGuard " + id), owner.getUUID(),
                level.dimension(), claimEdge.offset(8, 0, 0), UUID.randomUUID(), System.currentTimeMillis(),
                Kingdom.CapitalStatus.PRESENT);
        data.add(kingdom);
        Settlement city = data.settlement(kingdom.id());
        data.addCitizen(city.id(), citizen.getUUID());

        try {
            Cow cow = new Cow(EntityType.COW, level);
            cow.setPos(claimEdge.getX() + 2.5, claimEdge.getY(), claimEdge.getZ() + 0.5);
            Villager villager = new Villager(EntityType.VILLAGER, level);
            villager.setPos(claimEdge.getX() + 3.5, claimEdge.getY(), claimEdge.getZ() + 0.5);
            Horse horse = new Horse(EntityType.HORSE, level);
            horse.setPos(claimEdge.getX() + 4.5, claimEdge.getY(), claimEdge.getZ() + 0.5);
            horse.setOwnerUUID(owner.getUUID());
            ItemFrame frame = new ItemFrame(level, claimEdge.offset(5, 0, 0), Direction.UP);
            frame.setItem(new ItemStack(Items.DIAMOND), false);
            ArmorStand stand = new ArmorStand(level, claimEdge.getX() + 6.5, claimEdge.getY(), claimEdge.getZ() + 0.5);
            MinecartChest cart = new MinecartChest(level, claimEdge.getX() + 7.5, claimEdge.getY(), claimEdge.getZ() + 0.5);
            WanderingTrader trader = new WanderingTrader(EntityType.WANDERING_TRADER, level);
            trader.setPos(claimEdge.getX() + 2.5, claimEdge.getY(), claimEdge.getZ() + 2.5);
            Zombie zombie = new Zombie(EntityType.ZOMBIE, level);
            zombie.setPos(claimEdge.getX() + 3.5, claimEdge.getY(), claimEdge.getZ() + 2.5);

            // Attack & Use callbacks for outsider must fail on protected entities
            h.assertTrue(AttackEntityCallback.EVENT.invoker().interact(outsider, level, InteractionHand.MAIN_HAND, cow, new EntityHitResult(cow)) == InteractionResult.FAIL,
                    "Outsider cannot melee cow in claimed territory");
            h.assertTrue(UseEntityCallback.EVENT.invoker().interact(outsider, level, InteractionHand.MAIN_HAND, villager, new EntityHitResult(villager)) == InteractionResult.FAIL,
                    "Outsider cannot interact with private town villager");
            h.assertTrue(UseEntityCallback.EVENT.invoker().interact(outsider, level, InteractionHand.MAIN_HAND, horse, new EntityHitResult(horse)) == InteractionResult.FAIL,
                    "Outsider cannot mount/tamper with town horse");
            h.assertTrue(UseEntityCallback.EVENT.invoker().interact(outsider, level, InteractionHand.MAIN_HAND, frame, new EntityHitResult(frame)) == InteractionResult.FAIL,
                    "Outsider cannot rotate/take from claimed item frame");
            h.assertTrue(UseEntityCallback.EVENT.invoker().interact(outsider, level, InteractionHand.MAIN_HAND, stand, new EntityHitResult(stand)) == InteractionResult.FAIL,
                    "Outsider cannot interact with claimed armor stand");
            h.assertTrue(UseEntityCallback.EVENT.invoker().interact(outsider, level, InteractionHand.MAIN_HAND, cart, new EntityHitResult(cart)) == InteractionResult.FAIL,
                    "Outsider cannot open claimed chest minecart");

            // Public trader interaction stays allowed; damaging trader stays blocked
            h.assertTrue(UseEntityCallback.EVENT.invoker().interact(outsider, level, InteractionHand.MAIN_HAND, trader, new EntityHitResult(trader)) == InteractionResult.PASS,
                    "Public trader interaction remains open to visitors");
            h.assertTrue(AttackEntityCallback.EVENT.invoker().interact(outsider, level, InteractionHand.MAIN_HAND, trader, new EntityHitResult(trader)) == InteractionResult.FAIL,
                    "Public trader cannot be attacked by outsiders in claimed city");

            // Hostile mob and PvP remain allowed
            h.assertTrue(AttackEntityCallback.EVENT.invoker().interact(outsider, level, InteractionHand.MAIN_HAND, zombie, new EntityHitResult(zombie)) == InteractionResult.PASS,
                    "Hostile mobs remain attackable");
            h.assertTrue(AttackEntityCallback.EVENT.invoker().interact(outsider, level, InteractionHand.MAIN_HAND, owner, new EntityHitResult(owner)) == InteractionResult.PASS,
                    "PvP remains permitted");

            // Citizen is allowed
            h.assertTrue(UseEntityCallback.EVENT.invoker().interact(citizen, level, InteractionHand.MAIN_HAND, cart, new EntityHitResult(cart)) == InteractionResult.PASS,
                    "City citizen can access city chest minecart");
            h.assertTrue(AttackEntityCallback.EVENT.invoker().interact(citizen, level, InteractionHand.MAIN_HAND, cow, new EntityHitResult(cow)) == InteractionResult.PASS,
                    "City citizen can manage city livestock");

            // Direct/indirect damage: projectile, explosion, lightning, item frame, minecart, harmful potion
            Arrow outsiderArrow = new Arrow(EntityType.ARROW, level);
            outsiderArrow.setOwner(outsider);
            h.assertFalse(TerritoryProtection.projectileEntityAllowed(outsiderArrow, cow),
                    "Outsider arrow impact on claimed cow is blocked");
            h.assertFalse(frame.hurt(level.damageSources().arrow(outsiderArrow, outsider), 1.0F),
                    "Outsider arrow cannot knock item from claimed item frame");
            h.assertFalse(cart.hurt(level.damageSources().explosion(null), 10.0F),
                    "Explosion cannot destroy claimed chest minecart");
            h.assertFalse(TerritoryProtection.entityDamageAllowed(villager, level.damageSources().lightningBolt()),
                    "Lightning cannot grief claimed villager");

            ThrownPotion potion = new ThrownPotion(EntityType.POTION, level);
            potion.setOwner(outsider);
            h.assertFalse(cow.addEffect(new MobEffectInstance(MobEffects.POISON, 100), potion),
                    "Outsider splash poison cannot affect claimed livestock");
            h.assertTrue(cow.addEffect(new MobEffectInstance(MobEffects.REGENERATION, 100), potion),
                    "Beneficial effect is not blocked");

            // Cross-border hopper extraction blocked
            level.setBlock(claimEdge, Blocks.CHEST.defaultBlockState().setValue(ChestBlock.FACING, Direction.NORTH), 18);
            level.setBlock(wildernessEdge, Blocks.HOPPER.defaultBlockState().setValue(HopperBlock.FACING, Direction.WEST), 18);
            level.setBlock(claimEdge.above(), Blocks.CHEST.defaultBlockState(), 18);
            var chest = (ChestBlockEntity) level.getBlockEntity(claimEdge);
            chest.setItem(0, new ItemStack(Items.GOLD_INGOT, 4));
            var hopper = (HopperBlockEntity) level.getBlockEntity(wildernessEdge);
            hopper.setItem(0, new ItemStack(Items.IRON_INGOT, 1));
            level.setBlock(wildernessEdge, Blocks.HOPPER.defaultBlockState().setValue(HopperBlock.FACING, Direction.EAST), 18);
            hopper = (HopperBlockEntity) level.getBlockEntity(wildernessEdge);
            hopper.setItem(0, new ItemStack(Items.IRON_INGOT, 1));
            HopperBlockEntity.pushItemsTick(level, wildernessEdge, level.getBlockState(wildernessEdge), hopper);
            h.assertTrue(hopper.getItem(0).getCount() == 1, "Wilderness hopper cannot push into claimed chest");

            // Ownership transfer immediately updates entity access
            data.addCitizen(city.id(), outsider.getUUID());
            data.transferSettlement(city.id(), outsider.getUUID());
            h.assertTrue(UseEntityCallback.EVENT.invoker().interact(outsider, level, InteractionHand.MAIN_HAND, frame, new EntityHitResult(frame)) == InteractionResult.PASS,
                    "New city owner immediately gains entity access");
        } finally {
            data.deleteKingdom(kingdom.id());
            data.deleteSettlement(kingdom.id());
            level.setBlock(claimEdge, Blocks.AIR.defaultBlockState(), 18);
            level.setBlock(claimEdge.above(), Blocks.AIR.defaultBlockState(), 18);
            level.setBlock(wildernessEdge, Blocks.AIR.defaultBlockState(), 18);
        }
        h.succeed();
    }

    @GameTest(template = EMPTY_STRUCTURE, batch = "alpha_hardening")
    public void siegeZoneEnforcesLineOfSightWalkabilityConstructionLockAndAntiBunker(GameTestHelper h) throws Exception {
        ServerLevel level = h.getLevel();
        KingdomSavedData data = KingdomService.get(level.getServer()).data();
        int id = NEXT.incrementAndGet();
        BlockPos obelisk = new BlockPos(112_000 + id * 64 + 8, 100, 112_008);
        // Build flat open stone plaza (radius 15 around obelisk)
        for (int dx = -15; dx <= 15; dx++) {
            for (int dz = -15; dz <= 15; dz++) {
                level.setBlock(obelisk.offset(dx, -1, dz), Blocks.STONE.defaultBlockState(), 18);
                for (int dy = 0; dy <= 5; dy++) {
                    level.setBlock(obelisk.offset(dx, dy, dz), Blocks.AIR.defaultBlockState(), 18);
                }
            }
        }
        level.setBlock(obelisk, Blocks.OBSIDIAN.defaultBlockState(), 18);

        ServerPlayer attacker = mockPlayer(level, "SiegeAttacker" + id);
        ServerPlayer defender = mockPlayer(level, "SiegeDefender" + id);
        Kingdom defKingdom = new Kingdom(UUID.randomUUID(), new KingdomName("SiegeDef " + id), defender.getUUID(),
                level.dimension(), obelisk, UUID.randomUUID(), System.currentTimeMillis(), Kingdom.CapitalStatus.PRESENT);
        data.add(defKingdom);
        Settlement city = data.settlement(defKingdom.id());
        ObjectiveRecord activeSiege = new ObjectiveRecord(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                UUID.randomUUID(), defKingdom.id(), city.id(), defender.getUUID(), city.obeliskId(),
                level.dimension().location().toString(), obelisk, Objective.CAPTURE_CITY, State.ACTIVE,
                System.currentTimeMillis() - 60_000, System.currentTimeMillis() - 10_000, System.currentTimeMillis() + 600_000,
                0, 0, 30, 30, 0, false);
        data.warfare.put(activeSiege);

        try {
            // 1. Open plaza: accessible & clear LOS/walk path allows participation
            h.assertTrue(SiegeZone.isObeliskAccessible(level, obelisk), "Open plaza obelisk must be accessible");
            attacker.setPos(obelisk.getX() + 3.5, obelisk.getY(), obelisk.getZ() + 0.5);
            h.assertTrue(SiegeZone.canParticipate(level, obelisk, attacker), "Attacker in open plaza can participate");

            // 2. Construction lock prevents defender from building near besieged obelisk
            h.assertTrue(TerritoryProtection.denied(level, defender, obelisk.offset(2, 0, 0), CityPermission.BUILD),
                    "City owner cannot build inside besieged obelisk fortification lock");
            h.assertFalse(TerritoryProtection.denied(level, defender, obelisk.offset(2, 0, 0), CityPermission.INTERACT),
                    "Normal interactions (doors/obelisk) remain distinct from build lock");

            // 3. Solid wall between attacker and obelisk blocks through-wall capture
            for (int dz = -6; dz <= 6; dz++) {
                for (int dy = 0; dy <= 3; dy++) {
                    level.setBlock(obelisk.offset(2, dy, dz), Blocks.STONE.defaultBlockState(), 18);
                }
            }
            h.assertFalse(SiegeZone.canParticipate(level, obelisk, attacker),
                    "Attacker behind solid wall must not capture through wall");

            // 4. Sealed basement below obelisk blocks contesting
            for (int dx = -2; dx <= 2; dx++) {
                for (int dz = -2; dz <= 2; dz++) {
                    level.setBlock(obelisk.offset(dx, -4, dz), Blocks.STONE.defaultBlockState(), 18);
                    level.setBlock(obelisk.offset(dx, -3, dz), Blocks.AIR.defaultBlockState(), 18);
                    level.setBlock(obelisk.offset(dx, -2, dz), Blocks.AIR.defaultBlockState(), 18);
                }
            }
            defender.setPos(obelisk.getX() + 0.5, obelisk.getY() - 3.0, obelisk.getZ() + 0.5);
            h.assertFalse(SiegeZone.canParticipate(level, obelisk, defender),
                    "Defender in isolated basement must not contest obelisk");

            // 5. Completely sealing obelisk in a bunker triggers anti-bunker obstructed state
            for (int dx = -2; dx <= 2; dx++) {
                for (int dz = -2; dz <= 2; dz++) {
                    for (int dy = 0; dy <= 3; dy++) {
                        boolean wall = Math.abs(dx) == 2 || Math.abs(dz) == 2 || dy == 3;
                        if (wall) level.setBlock(obelisk.offset(dx, dy, dz), Blocks.STONE.defaultBlockState(), 18);
                    }
                }
            }
            h.assertFalse(SiegeZone.isObeliskAccessible(level, obelisk),
                    "Bunkered obelisk must be flagged as inaccessible/obstructed");
            attacker.setPos(obelisk.getX() + 12.5, obelisk.getY(), obelisk.getZ() + 0.5);
            h.assertTrue(SiegeZone.canParticipatePerimeter(obelisk, attacker),
                    "Perimeter capture allows attackers to pressure a bunkered obelisk");
        } finally {
            data.warfare.recordOutcome(activeSiege.update(State.CANCELLED, activeSiege.readyAt(), activeSiege.endsAt(),
                    System.currentTimeMillis(), 0, 0, false));
            data.deleteKingdom(defKingdom.id());
            data.deleteSettlement(defKingdom.id());
        }
        h.succeed();
    }

    private static ServerPlayer mockPlayer(ServerLevel level, String name) {
        var player = new ServerPlayer(level.getServer(), level, new GameProfile(UUID.randomUUID(), name), ClientInformation.createDefault()) {
            @Override public void displayClientMessage(Component message, boolean overlay) { }
        };
        player.setPos(0, 100, 0);
        return player;
    }
}
