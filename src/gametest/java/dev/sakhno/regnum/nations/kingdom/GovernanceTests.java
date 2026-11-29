package dev.sakhno.regnum.nations.kingdom;

import java.util.*;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.*;
import net.minecraft.nbt.*;
import net.minecraft.world.level.Level;

public final class GovernanceTests implements FabricGameTest {
    private static final UUID STATE=new UUID(1,1), HEAD=new UUID(0,1), A=new UUID(0,2), B=new UUID(0,3);
    private KingdomSavedData realm() throws FoundingException {
        var data=new KingdomSavedData();
        data.add(new Kingdom(STATE,new KingdomName("Governance"),HEAD,Level.OVERWORLD,BlockPos.ZERO,new UUID(2,1),1,Kingdom.CapitalStatus.UNRESOLVED));
        data.addCitizen(STATE,A); data.addCitizen(STATE,B);
        return data;
    }
    private KingdomSavedData reload(GameTestHelper h,KingdomSavedData data) throws FoundingException {
        var save=data.save(new CompoundTag(),h.getLevel().registryAccess());
        var copy=KingdomSavedData.load(save,h.getLevel().registryAccess());
        copy.requireAvailable();
        h.assertTrue(save.equals(copy.save(new CompoundTag(),h.getLevel().registryAccess())),"Idempotent governance save");
        return copy;
    }
    private void reject(Runnable action) {
        try { action.run(); } catch (IllegalArgumentException expected) { return; }
        throw new AssertionError("Unauthorized or stale operation succeeded");
    }
    @GameTest(template=EMPTY_STRUCTURE)
    public void reformsRequireMajorityAndRecoveryConsumesOldElection(GameTestHelper h) throws Exception {
        var d=realm(); var g=d.governance;
        g.establish(STATE,HEAD,Governance.Form.REPUBLIC,null,1,0);
        UUID original=g.charter(STATE).ballot;
        UUID reform=g.propose(STATE,HEAD,Governance.Motion.FOUND_COUNCIL,A,4);
        reject(() -> g.resign(STATE,HEAD,original,5));
        g.decide(STATE,A,reform,true,6);
        g.decide(STATE,B,reform,true,7);
        h.assertTrue(g.form(STATE)==Governance.Form.COUNCIL && g.charter(STATE).seats.equals(Set.of(HEAD,A)),"Majority ratifies exact founding seats");
        UUID back=g.propose(STATE,A,Governance.Motion.FOUND_REPUBLIC,HEAD,8);
        g.decide(STATE,A,back,true,9); g.decide(STATE,HEAD,back,true,10);
        reject(() -> g.resign(STATE,HEAD,original,11));
        g.configureTerm(STATE,HEAD,365);
        long deadline=g.charter(STATE).deadline;
        h.assertTrue(deadline==24010,"An incumbent cannot extend the current deadline");
        g.resign(STATE,HEAD,g.charter(STATE).ballot,12); g.advance(20);
        UUID early=g.charter(STATE).ballot;
        g.nominate(STATE,B,early,21);
        g.recover(STATE,HEAD,A,22);
        reject(() -> g.nominate(STATE,B,early,23));
        reject(() -> g.recover(STATE,HEAD,B,23));
        h.assertTrue(reload(h,d).byId(STATE).rulerId().equals(A),"Stale simultaneous recovery cannot replace the new head");
        h.succeed();
    }
    @GameTest(template=EMPTY_STRUCTURE)
    public void expiredMotionsAndMalformedPageAreRejected(GameTestHelper h) throws Exception {
        var d=realm(); var g=d.governance;
        g.establish(STATE,HEAD,Governance.Form.COUNCIL,A,1,0);
        UUID proposal=g.propose(STATE,A,Governance.Motion.SEAT,B,20);
        g.decide(STATE,A,proposal,true,21);
        reject(() -> g.decide(STATE,HEAD,proposal,true,24020));
        g.advance(24020);
        h.assertTrue(g.charter(STATE).proposal==null && !g.charter(STATE).seats.contains(B),"An offline majority cannot be inferred");
        var buf=new net.minecraft.network.RegistryFriendlyByteBuf(io.netty.buffer.Unpooled.buffer(),h.getLevel().registryAccess());
        try {
            net.minecraft.network.chat.ComponentSerialization.STREAM_CODEC.encode(buf,net.minecraft.network.chat.Component.literal("Folio"));
            buf.writeVarInt(17);
            try {
                dev.sakhno.regnum.nations.networking.GovernancePage.CODEC.decode(buf);
                throw new AssertionError("Oversized governance page accepted");
            } catch(io.netty.handler.codec.DecoderException expected) { }
        } finally { buf.release(); }
        h.succeed();
    }
    @GameTest(template=EMPTY_STRUCTURE)
    public void countingFixtureForDedicatedRestart(GameTestHelper h) throws Exception {
        var d=realm(); var g=d.governance;
        g.establish(STATE,HEAD,Governance.Form.REPUBLIC,null,1,-72000);
        g.advance(-48000); UUID ballot=g.charter(STATE).ballot;
        g.nominate(STATE,A,ballot,-47999); g.advance(-24000); g.vote(STATE,B,ballot,A,-23999); g.advance(0);
        var path=h.getLevel().getServer().getWorldPath(net.minecraft.world.level.storage.LevelResource.ROOT)
                .toAbsolutePath().normalize().resolveSibling("release-migrations");
        java.nio.file.Files.createDirectories(path);
        var root=new CompoundTag(); root.putInt("DataVersion",3955); root.put("data",d.save(new CompoundTag(),h.getLevel().registryAccess()));
        NbtIo.writeCompressed(root,path.resolve("governance-counting.dat"));
        g.advance(20);
        h.assertTrue(g.charter(STATE).lastResult.winner().equals(A),"First tick after this fixture elects the registered candidate");
        h.succeed();
    }
    @GameTest(template=EMPTY_STRUCTURE)
    public void republicanElectionSurvivesCountingRestart(GameTestHelper h) throws Exception {
        var d=realm(); var g=d.governance;
        g.establish(STATE,HEAD,Governance.Form.REPUBLIC,null,1,0);
        g.advance(24000); var id=g.charter(STATE).ballot;
        g.nominate(STATE,A,id,24000); g.nominate(STATE,B,id,24001);
        reject(() -> g.establish(STATE,HEAD,Governance.Form.COUNCIL,B,7,24001));
        g.advance(48000); g.vote(STATE,A,id,A,48001); g.vote(STATE,B,id,B,48001);
        reject(() -> g.vote(STATE,B,id,A,48002));
        reject(() -> g.vote(STATE,UUID.randomUUID(),id,B,48002));
        g.advance(72000);
        d=reload(h,d); d.governance.advance(72020);
        h.assertTrue(d.byId(STATE).rulerId().equals(A) && d.role(STATE,HEAD)==CityRole.OWNER,"Tie elects lowest UUID and preserves the mayor");
        var treasury=dev.sakhno.regnum.nations.api.v1.EconomyPermission.ECONOMY_WITHDRAW_TREASURY;
        var local=dev.sakhno.regnum.nations.api.v1.EntityRef.city(STATE);
        var national=dev.sakhno.regnum.nations.api.v1.EntityRef.kingdom(STATE);
        h.assertTrue(d.economyAllows(national,A,treasury) && !d.economyAllows(local,A,treasury)
                && d.economyAllows(local,HEAD,treasury) && !d.economyAllows(national,HEAD,treasury),
                "Election updates the existing Economy authorization independently for each treasury");
        d=reload(h,d); d.governance.advance(72040);
        h.assertTrue(d.governance.charter(STATE).history.size()==2,"Counting cannot execute twice");
        d.governance.advance(74000); d.governance.advance(98000); d.governance.advance(122000); d.governance.advance(146000); d.governance.advance(146020);
        h.assertTrue(d.governance.charter(STATE).stage==Governance.Stage.CANCELLED && d.byId(STATE).rulerId().equals(A),"Vacant ballot retains incumbent");
        h.succeed();
    }
    @GameTest(template=EMPTY_STRUCTURE)
    public void councilRequiresMajorityAndInvalidatesDepartures(GameTestHelper h) throws Exception {
        var d=realm(); var g=d.governance;
        g.establish(STATE,HEAD,Governance.Form.COUNCIL,A,7,0);
        UUID first=g.propose(STATE,A,Governance.Motion.SEAT,B,100);
        g.decide(STATE,HEAD,first,true,101);
        reject(() -> g.decide(STATE,HEAD,first,true,102));
        h.assertTrue(!g.charter(STATE).seats.contains(B),"One of two seats cannot appoint");
        var copy=reload(h,d); var after=copy.governance;
        after.decide(STATE,A,first,true,104);
        reject(() -> after.decide(STATE,A,first,true,105));
        UUID chair=after.propose(STATE,A,Governance.Motion.ELECT_CHAIR,B,106);
        copy.removeCitizen(STATE,B);
        reject(() -> after.decide(STATE,HEAD,chair,true,107));
        UUID next=after.propose(STATE,A,Governance.Motion.ELECT_CHAIR,A,108);
        after.decide(STATE,HEAD,next,true,109); after.decide(STATE,A,next,true,110);
        h.assertTrue(copy.byId(STATE).rulerId().equals(A),"Council installs approved chair");
        after.propose(STATE,A,Governance.Motion.RESTORE_MONARCHY,A,120);
        copy.deleteKingdom(STATE); copy=reload(h,copy);
        h.assertTrue(copy.settlement(STATE).sovereign()==null && copy.settlement(STATE).ownerId().equals(HEAD),"Active proposal cannot survive the realm or remove the city");
        h.succeed();
    }
    @GameTest(template=EMPTY_STRUCTURE)
    public void officesRespectMunicipalBoundaries(GameTestHelper h) throws Exception {
        var d=realm(); d.transferRuler(STATE,A); var g=d.governance;
        reject(() -> g.define(true,STATE,A,"mayor",Set.of("INVITE")));
        reject(() -> g.define(false,STATE,A,"mint",Set.of("ECONOMY_WITHDRAW_TREASURY")));
        g.define(true,STATE,HEAD,"warden",Set.of("EXPAND_TERRITORY"));
        reject(() -> g.appoint(true,STATE,B,"warden",B));
        g.appoint(true,STATE,HEAD,"warden",B);
        g.define(false,STATE,A,"herald",Set.of("MANAGE_HERALDRY"));
        g.appoint(false,STATE,A,"herald",B);
        var copy=reload(h,d);
        h.assertTrue(CityPermissions.allows(copy,copy.settlement(STATE),B,CityPermission.EXPAND_TERRITORY)
                && KingdomPermissions.allows(copy,STATE,B,KingdomPermission.MANAGE_HERALDRY),"Scoped grants survive reload");
        copy.governance.appoint(true,STATE,HEAD,"none",B);
        h.assertTrue(!CityPermissions.allows(copy,copy.settlement(STATE),B,CityPermission.EXPAND_TERRITORY),"Revocation is immediate");
        copy.removeCitizen(STATE,B); copy.addCitizen(STATE,B);
        h.assertTrue(!KingdomPermissions.allows(copy,STATE,B,KingdomPermission.MANAGE_HERALDRY),"Rejoining cannot resurrect office");
        copy.deleteKingdom(STATE); copy.governance.appoint(true,STATE,HEAD,"warden",B);
        h.assertTrue(CityPermissions.allows(copy,copy.settlement(STATE),B,CityPermission.EXPAND_TERRITORY),"Independent city can appoint officials");
        h.succeed();
    }
    @GameTest(template=EMPTY_STRUCTURE)
    public void stateOfficeRevocationClearsCityInvitations(GameTestHelper h) throws Exception {
        var data = realm();
        var governance = data.governance;
        UUID city = new UUID(1, 2), owner = new UUID(0, 4);
        data.addSettlement(new Settlement(city, new KingdomName("Independent"), owner, owner,
                Level.OVERWORLD, new BlockPos(32, 0, 0), new UUID(2, 2), 1,
                Kingdom.CapitalStatus.UNRESOLVED, null, 1, false));

        governance.define(false, STATE, HEAD, "envoy", Set.of("INVITE_CITY"));
        governance.appoint(false, STATE, HEAD, "envoy", A);
        h.assertTrue(data.canInviteCity(STATE, A), "The envoy can invite an independent city");
        var first = new KingdomSavedData.CityInvitation(new UUID(3, 1), STATE, city, A, 1);
        data.addCityInvitation(first);
        governance.appoint(false, STATE, HEAD, "none", A);
        h.assertTrue(data.cityInvitation(first.id()) == null, "Revoking the office clears its invitation");

        governance.appoint(false, STATE, HEAD, "envoy", A);
        var second = new KingdomSavedData.CityInvitation(new UUID(3, 2), STATE, city, A, 2);
        data.addCityInvitation(second);
        governance.define(false, STATE, HEAD, "envoy", Set.of("MANAGE_HERALDRY"));
        h.assertTrue(data.cityInvitation(second.id()) == null, "Removing INVITE_CITY from the office clears its invitation");

        var replacement = new KingdomSavedData.CityInvitation(new UUID(3, 3), STATE, city, HEAD, 3);
        data.addCityInvitation(replacement);
        governance.appoint(false, STATE, HEAD, "none", A);
        h.assertTrue(replacement.equals(data.cityInvitation(replacement.id())), "A current invitation remains valid");
        h.succeed();
    }
    @GameTest(template=EMPTY_STRUCTURE)
    public void schemaTenMigrationAndFuturePolicyQuarantine(GameTestHelper h) throws Exception {
        var old=realm().save(new CompoundTag(),h.getLevel().registryAccess());
        old.remove("Governance"); old.putInt("Version",10);
        old.getList("Kingdoms",Tag.TAG_COMPOUND).getCompound(0).putString("Government","unspecified");
        var d=reload(h,KingdomSavedData.load(old,h.getLevel().registryAccess()));
        h.assertTrue(d.byId(STATE).rulerId().equals(HEAD) && d.governance.charter(STATE).ballot==null && d.citizens(STATE).contains(B),"0.12 migration preserves leaders and citizens without elections");
        var future=d.save(new CompoundTag(),h.getLevel().registryAccess());
        future.getCompound("Governance").putInt("Version",17);
        var blocked=KingdomSavedData.load(future,h.getLevel().registryAccess());
        h.assertTrue(!blocked.available() && blocked.save(new CompoundTag(),h.getLevel().registryAccess()).equals(future),"Unknown governance data retained verbatim");
        h.succeed();
    }
}
