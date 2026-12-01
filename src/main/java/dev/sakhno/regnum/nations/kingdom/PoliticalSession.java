package dev.sakhno.regnum.nations.kingdom;

import dev.sakhno.regnum.nations.RegnumNations;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.function.Predicate;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.server.level.ServerPlayer;

/** Regnum Auth is optional. With it installed, packet actions and siege presence require a login. */
final class PoliticalSession {
    private static final Predicate<ServerPlayer> AUTHENTICATED=resolve();

    private PoliticalSession() { }

    static boolean allows(ServerPlayer player) { return AUTHENTICATED.test(player); }

    private static Predicate<ServerPlayer> resolve() {
        if (!FabricLoader.getInstance().isModLoaded("regnum-auth")) return player -> true;
        try {
            var auth=Class.forName("zooller.regnum.AuthManager",false,PoliticalSession.class.getClassLoader());
            var authenticated=MethodHandles.publicLookup().findStatic(auth,"isAuthenticated",MethodType.methodType(boolean.class,ServerPlayer.class));
            return player -> {
                try { return (boolean) authenticated.invokeExact(player); }
                catch (RuntimeException|Error failure) { throw failure; }
                catch (Throwable failure) { throw new IllegalStateException("Unable to check Regnum Auth session",failure); }
            };
        } catch (ReflectiveOperationException|LinkageError failure) {
            RegnumNations.LOGGER.error("Regnum Auth session integration unavailable; Nations player operations are locked",failure);
            return player -> false;
        }
    }
}
