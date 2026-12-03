package dev.sakhno.regnum.nations.kingdom;

import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
import com.mojang.authlib.properties.Property;
import dev.sakhno.regnum.nations.RegnumNations;
import dev.sakhno.regnum.nations.networking.CitizenPortraits;
import java.lang.reflect.Method;
import java.time.Duration;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import net.minecraft.Util;

/** Optional bridge to SkinsRestorer's stored selections, with no runtime dependency. */
final class StoredCitizenSkins {
    private static final Api API = detect();
    private static final Cache<UUID, CompletableFuture<Property>> CACHE = CacheBuilder.newBuilder()
            .maximumSize(256).expireAfterWrite(Duration.ofSeconds(45)).build();

    private StoredCitizenSkins() { }

    static CompletableFuture<Property> search(UUID uuid) {
        if (API == null) return CompletableFuture.completedFuture(null);
        return CACHE.asMap().computeIfAbsent(uuid, id ->
                CompletableFuture.supplyAsync(() -> API.lookup(id), Util.backgroundExecutor()));
    }

    private static Api detect() {
        try {
            return new Api(Class.forName("net.skinsrestorer.api.SkinsRestorerProvider").getMethod("get"),
                    Class.forName("net.skinsrestorer.api.SkinsRestorer").getMethod("getPlayerStorage"),
                    Class.forName("net.skinsrestorer.api.storage.PlayerStorage").getMethod("getSkinOfPlayer", UUID.class),
                    Class.forName("net.skinsrestorer.api.property.SkinProperty").getMethod("getValue"),
                    Class.forName("net.skinsrestorer.api.property.SkinProperty").getMethod("getSignature"));
        } catch (ReflectiveOperationException | LinkageError ignored) {
            return null;
        }
    }

    private record Api(Method provider, Method storage, Method skin, Method value, Method signature) {
        Property lookup(UUID player) {
            try {
                Object stored = ((Optional<?>)skin.invoke(storage.invoke(provider.invoke(null)), player)).orElse(null);
                if (stored == null) return null;
                Property textures = new Property("textures", (String)value.invoke(stored), (String)signature.invoke(stored));
                return CitizenPortraits.supported(textures) ? textures : null;
            } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
                RegnumNations.LOGGER.debug("Stored citizen skin lookup failed", error);
                return null;
            }
        }
    }
}
