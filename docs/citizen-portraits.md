# Citizen portraits

The client uses the live player-list skin and packed `textures` property when
available. The server can send a bounded optional companion packet containing
properties for the current authorized citizen page. It reads the online
GameProfile, then the local profile cache and installed Fabric skin sources.
A SkinRestorer-style mod that applies properties to the GameProfile needs
no Nations-specific configuration.

The optional SkinsRestorer API bridge reads saved selections via
`PlayerStorage.getSkinOfPlayer(UUID)`. Storage work runs outside the tick thread
and is cached briefly. Returned values are still tied to the citizen page
sequence. No name-to-account lookup or Mojang session-server lookup is required
by Nations. Minecraft's standard texture downloader handles download, validation,
and image caching for supplied properties. The client uses its vanilla default
head when a texture is unavailable. The portrait cache is bounded and cleared
on disconnect.

A Fabric provider with in-memory `textures` properties can declare an optional
entrypoint in `fabric.mod.json`.

```json
{
  "entrypoints": {
    "regnum-nations:civic-skins": ["example.skins.CachedCivicSkins"]
  }
}
```

Implement `dev.sakhno.regnum.nations.api.skin.CitizenSkinProvider` and return
the cached property from `cachedTextures(UUID)`. Keep the value and any signature
together. Return an empty result during asynchronous refresh or when the skin is
unavailable. Calls are made on the server thread for players already disclosed
in the current roster, so use in-memory data in the callback.

SkinsRestorer uses an applied profile property independently of its stored
selection. [Skin lifecycle](https://skinsrestorer.net/docs/concepts/skin-lifecycle) ·
[Stored player skin API](https://jd.skinsrestorer.net/net/skinsrestorer/api/storage/PlayerStorage.html#getSkinOfPlayer(java.util.UUID))
