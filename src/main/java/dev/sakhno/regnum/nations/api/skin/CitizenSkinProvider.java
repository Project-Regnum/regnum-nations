package dev.sakhno.regnum.nations.api.skin;

import com.mojang.authlib.properties.Property;
import java.util.Optional;
import java.util.UUID;

/** Optional Fabric entrypoint "regnum-nations:civic-skins" for provider-cached profile data.
 * Runs on the server thread for already disclosed roster rows. Return a local textures
 * property or empty. Perform disk, database and HTTP work outside this callback.
 */
@FunctionalInterface
public interface CitizenSkinProvider {
    Optional<Property> cachedTextures(UUID player);
}
