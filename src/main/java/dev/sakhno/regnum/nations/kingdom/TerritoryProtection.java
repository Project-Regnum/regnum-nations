package dev.sakhno.regnum.nations.kingdom;

import dev.sakhno.regnum.nations.chat.ChatUi;
import java.util.UUID;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.player.AttackBlockCallback;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.AreaEffectCloud;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.OwnableEntity;
import net.minecraft.world.entity.ambient.AmbientCreature;
import net.minecraft.world.entity.animal.AbstractGolem;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.animal.WaterAnimal;
import net.minecraft.world.entity.animal.allay.Allay;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.decoration.BlockAttachedEntity;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.npc.AbstractVillager;
import net.minecraft.world.entity.npc.WanderingTrader;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.vehicle.VehicleEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.piston.PistonStructureResolver;

public final class TerritoryProtection {
	private TerritoryProtection() { }

	public static void initialize() {
		PlayerBlockBreakEvents.BEFORE.register((level, player, pos, state, entity) -> !anchorDenied(level, player, pos) && !denied(level, player, pos));
		AttackBlockCallback.EVENT.register((player, level, hand, pos, direction) ->
				(anchorDenied(level, player, pos) || denied(level, player, pos)) ? InteractionResult.FAIL : InteractionResult.PASS);
		UseBlockCallback.EVENT.register((player, level, hand, hit) -> {
			// A verified capital is a public kingdom interface. It consumes normal block use;
			// sneaking/item placement still follows the existing protection checks.
			if (level instanceof ServerLevel serverLevel && !player.isShiftKeyDown()
					&& level.getBlockEntity(hit.getBlockPos()) instanceof dev.sakhno.regnum.nations.block.KingdomObeliskBlockEntity obelisk) {
				var service = KingdomService.get(serverLevel.getServer());
				Settlement city = service.data().cityAt(level.dimension(), hit.getBlockPos());
				if (city != null && city.obeliskId().equals(obelisk.getObeliskId())
						&& (city.legacyAnchor() || obelisk instanceof dev.sakhno.regnum.nations.block.CityObeliskBlockEntity)) return InteractionResult.PASS;
				Kingdom capital = KingdomService.get(serverLevel.getServer()).data().atCapital(level.dimension(), hit.getBlockPos());
				if (capital != null && capital.capitalObeliskId().equals(obelisk.getObeliskId())
						&& (obelisk.getKingdomId() == null || capital.id().equals(obelisk.getKingdomId()))) return InteractionResult.PASS;
			}
			// Check the clicked block and adjacent effect/placement location, including offhand/sneaking use.
			if (denied(level, player, hit.getBlockPos(), CityPermission.INTERACT)
					|| denied(level, player, hit.getBlockPos().relative(hit.getDirection()), CityPermission.INTERACT)) return InteractionResult.FAIL;
			return InteractionResult.PASS;
		});
		AttackEntityCallback.EVENT.register((player, level, hand, entity, hitResult) -> {
			if (!TerritoryProtectionConfig.entities || !isProtectedEntity(entity)) return InteractionResult.PASS;
			return deniedEntity(level, player, entity.blockPosition(), CityPermission.BUILD) ? InteractionResult.FAIL : InteractionResult.PASS;
		});
		UseEntityCallback.EVENT.register((player, level, hand, entity, hitResult) -> {
			if (!TerritoryProtectionConfig.entities || !isProtectedEntity(entity)) return InteractionResult.PASS;
			if (isPublicNpc(entity) || isTamedOwner(entity, player)) return InteractionResult.PASS;
			return deniedEntity(level, player, entity.blockPosition(), CityPermission.INTERACT) ? InteractionResult.FAIL : InteractionResult.PASS;
		});
		ServerLivingEntityEvents.ALLOW_DAMAGE.register((entity, source, amount) -> entityDamageAllowed(entity, source));
	}

	private static boolean anchorDenied(Level level, Player player, BlockPos pos) {
		if (level instanceof ServerLevel serverLevel && ObeliskRelocationService.protectedAnchor(serverLevel, pos)) {
			ChatUi.warn(player, ChatUi.text("relocation.regnum-nations.protected"), true);
			return true;
		}
		return false;
	}

	public static boolean siegeLocked(Level level, Player player, BlockPos pos) {
		if (level instanceof ServerLevel serverLevel && SiegeZone.blocksConstruction(serverLevel, pos)) {
			if (player != null) ChatUi.warn(player, ChatUi.text("warfare.regnum-nations.siege_zone_locked"), true);
			return true;
		}
		return false;
	}

	public static boolean denied(Level level, Player player, BlockPos pos) {
		return denied(level, player, pos, CityPermission.BUILD);
	}

	public static boolean denied(Level level, Player player, BlockPos pos, CityPermission permission) {
		if (!(level instanceof ServerLevel serverLevel)) return false;
		if (permission == CityPermission.BUILD && siegeLocked(serverLevel, player, pos)) return true;
		if (ClaimService.canAccess(serverLevel, player, pos, permission)) return false;
		if (player != null) ChatUi.warn(player, ChatUi.text("message.regnum-nations.territory.protected"), true);
		return true;
	}

	private static boolean deniedEntity(Level level, Player player, BlockPos pos, CityPermission permission) {
		if (!(level instanceof ServerLevel serverLevel)) return false;
		if (ClaimService.canAccess(serverLevel, player, pos, permission)) return false;
		if (player != null) ChatUi.warn(player, ChatUi.text("message.regnum-nations.territory.protected"), true);
		return true;
	}

	public static boolean terrainAllowed(Level level, BlockPos pos) {
		return !(level instanceof ServerLevel server) || (!SiegeZone.blocksConstruction(server, pos) && ClaimService.canChangeTerrain(server, pos));
	}

	public static boolean transferAllowed(Object level, BlockPos source, BlockPos target) {
		return !(level instanceof ServerLevel server)
				|| (!SiegeZone.blocksConstruction(server, target) && ClaimService.sameTerritory(server, source, target));
	}

	/** Resolve the entire sticky graph before triggerEvent makes its first write (including retraction). */
	public static boolean pistonAllowed(Level level, BlockPos piston, Direction facing, boolean extending, boolean sticky) {
		if (!TerritoryProtectionConfig.pistons || !(level instanceof ServerLevel server)) return true;
		if (SiegeZone.blocksConstruction(server, piston) || SiegeZone.blocksConstruction(server, piston.relative(facing))) return false;
		if (!transferAllowed(level, piston, piston.relative(facing))) return false;
		if (!extending && !sticky) return true;
		// Vanilla can finalize a still-extending block before resolving a rapid sticky retraction.
		if (!extending && level.getBlockEntity(piston.relative(facing, 2)) instanceof net.minecraft.world.level.block.piston.PistonMovingBlockEntity
				&& !transferAllowed(level, piston, piston.relative(facing, 2))) return false;
		var movement = new PistonStructureResolver(level, piston, facing, extending);
		if (!movement.resolve()) return true; // Vanilla handles an immovable structure.
		Direction travel = extending ? facing : facing.getOpposite();
		for (BlockPos source : movement.getToPush()) {
			if (SiegeZone.blocksConstruction(server, source) || SiegeZone.blocksConstruction(server, source.relative(travel))
					|| !transferAllowed(level, piston, source) || !transferAllowed(level, piston, source.relative(travel))) return false;
		}
		for (BlockPos destroyed : movement.getToDestroy()) {
			if (SiegeZone.blocksConstruction(server, destroyed) || !transferAllowed(level, piston, destroyed)) return false;
		}
		return true;
	}

	/** Real player/projectile permissions stay centralized; mobs and ownerless projectiles have none. */
	public static boolean entityAllowed(Level level, Entity entity, BlockPos pos, CityPermission permission) {
		if (!(level instanceof ServerLevel server)) return true;
		UUID actorId = resolveActorId(entity);
		return ClaimService.canAccess(server, actorId, pos, permission);
	}

	/** Entities protected from unauthorized damage and tampering inside claimed cities. Players and hostile mobs are excluded. */
	public static boolean isProtectedEntity(Entity entity) {
		if (entity == null || entity instanceof Player || entity instanceof Enemy) return false;
		if (entity instanceof Animal || entity instanceof AbstractVillager || entity instanceof WaterAnimal
				|| entity instanceof AmbientCreature || entity instanceof Allay || entity instanceof AbstractGolem
				|| entity instanceof BlockAttachedEntity || entity instanceof ArmorStand || entity instanceof VehicleEntity
				|| entity instanceof EndCrystal) {
			return true;
		}
		return isRegnumNpc(entity);
	}

	/** Public merchants and companion-mod NPCs remain interactable by visitors; damage/griefing stays blocked. */
	public static boolean isPublicNpc(Entity entity) {
		return entity instanceof WanderingTrader || isRegnumNpc(entity);
	}

	private static boolean isRegnumNpc(Entity entity) {
		ResourceLocation id = BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType());
		if (id == null) return false;
		String ns = id.getNamespace();
		return ns.equals("regnum-economy") || ns.startsWith("regnum-") || ns.equals("project-reigns");
	}

	private static boolean isTamedOwner(Entity entity, Player player) {
		if (player == null || !(entity instanceof OwnableEntity ownable)) return false;
		return player.getUUID().equals(ownable.getOwnerUUID());
	}

	/** Central damage gate for living, hanging, armor stand, and vehicle entities inside claimed territories. */
	public static boolean entityDamageAllowed(Entity target, DamageSource source) {
		if (target == null || source == null || !(target.level() instanceof ServerLevel server) || !isProtectedEntity(target)) return true;
		if (source.is(DamageTypeTags.BYPASSES_INVULNERABILITY)) return true;
		BlockPos pos = target.blockPosition();
		KingdomSavedData data = KingdomService.get(server.getServer()).data();
		if (data.available() && data.claimOwner(ClaimPos.at(server.dimension(), pos)) == null) return true;

		if (source.is(DamageTypeTags.IS_EXPLOSION)) {
			return !TerritoryProtectionConfig.explosions;
		}
		if (!TerritoryProtectionConfig.entities) return true;
		if (source.is(DamageTypeTags.IS_LIGHTNING)) return false;

		UUID actorId = resolveSourceActorId(source);
		if (actorId != null) {
			if (ClaimService.canAccess(server, actorId, pos, CityPermission.BUILD)) return true;
			if (source.getEntity() instanceof Player directPlayer) {
				ChatUi.warn(directPlayer, ChatUi.text("message.regnum-nations.territory.protected"), true);
			}
			return false;
		}
		// Block ownerless projectiles and area-effect clouds (e.g., cross-border dispensers).
		Entity direct = source.getDirectEntity();
		if (direct instanceof Projectile || direct instanceof AreaEffectCloud) return false;
		// Non-living decorations/vehicles have no natural hostile-mob attackers; block unattributed entity damage.
		if ((target instanceof BlockAttachedEntity || target instanceof VehicleEntity || target instanceof ArmorStand) && source.getEntity() != null) {
			return false;
		}
		return true;
	}

	/** Guards projectile entity impacts (arrows, tridents, snowballs, eggs, fishing hooks) against protected entities. */
	public static boolean projectileEntityAllowed(Projectile projectile, Entity target) {
		if (!TerritoryProtectionConfig.entities || projectile == null || !isProtectedEntity(target)) return true;
		if (!(target.level() instanceof ServerLevel server)) return true;
		BlockPos pos = target.blockPosition();
		KingdomSavedData data = KingdomService.get(server.getServer()).data();
		if (data.available() && data.claimOwner(ClaimPos.at(server.dimension(), pos)) == null) return true;
		UUID actorId = resolveActorId(projectile);
		if (actorId == null) return false;
		if (ClaimService.canAccess(server, actorId, pos, CityPermission.BUILD)) return true;
		if (projectile.getOwner() instanceof Player player) {
			ChatUi.warn(player, ChatUi.text("message.regnum-nations.territory.protected"), true);
		}
		return false;
	}

	/** Guards harmful status effects (splash/lingering potions) applied to protected entities in claimed land. */
	public static boolean harmfulEffectAllowed(Entity target, Entity source) {
		if (!TerritoryProtectionConfig.entities || !isProtectedEntity(target)) return true;
		if (!(target.level() instanceof ServerLevel server)) return true;
		BlockPos pos = target.blockPosition();
		KingdomSavedData data = KingdomService.get(server.getServer()).data();
		if (data.available() && data.claimOwner(ClaimPos.at(server.dimension(), pos)) == null) return true;
		if (source == null) return true;
		UUID actorId = resolveActorId(source);
		if (actorId != null) return ClaimService.canAccess(server, actorId, pos, CityPermission.BUILD);
		return !(source instanceof Projectile || source instanceof AreaEffectCloud);
	}

	private static UUID resolveSourceActorId(DamageSource source) {
		UUID actor = resolveActorId(source.getEntity());
		return actor != null ? actor : resolveActorId(source.getDirectEntity());
	}

	private static UUID resolveActorId(Entity entity) {
		if (entity == null) return null;
		if (entity instanceof Player player) return player.getUUID();
		if (entity instanceof Projectile projectile) return resolveActorId(projectile.getOwner());
		if (entity instanceof AreaEffectCloud cloud) return resolveActorId(cloud.getOwner());
		if (entity instanceof OwnableEntity ownable) return ownable.getOwnerUUID();
		return null;
	}
}

