package dev.sakhno.regnum.nations.kingdom;

import dev.sakhno.regnum.nations.kingdom.WarfareData.*;
import dev.sakhno.regnum.nations.networking.InterstatePayloads;
import dev.sakhno.regnum.nations.networking.WarfarePayloads.*;
import java.time.Instant;
import java.time.LocalTime;
import java.util.UUID;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;

public final class WarfareTests implements FabricGameTest {
    @GameTest(template=EMPTY_STRUCTURE,batch="warfare")
    public void siegeMustFitUtcWindow(GameTestHelper h) {
        var window=new WarfareConfig.Schedule(LocalTime.of(22,0),4*3600,3600,1800);
        var overnight=Instant.parse("2026-10-24T23:35:00Z");
        h.assertTrue(window.nextStart(overnight.toEpochMilli())==overnight.plusSeconds(3600).toEpochMilli(),
                "An overnight window continues at UTC midnight");
        var tooLate=Instant.parse("2026-10-25T00:35:00Z");
        h.assertTrue(window.nextStart(tooLate.toEpochMilli())==Instant.parse("2026-10-25T22:00:00Z").toEpochMilli(),
                "Notice and complete battle must both fit without local DST");
        h.succeed();
    }

    @GameTest(template=EMPTY_STRUCTURE,batch="warfare")
    public void legacyVictoryIsArchivedAndUnknownExtensionRetained(GameTestHelper h) throws Exception {
        try (var fixture=new CitizenshipTests.Fixture(h,false)) {
            var attacker=state(fixture,fixture.player());
            var defender=state(fixture,fixture.player());
            var city=fixture.data.settlement(defender.capitalSettlementId());
            fixture.data.warfare.recordOutcome(victory(attacker,defender,city,UUID.randomUUID()));
            var old=(CompoundTag) fixture.data.warfare.save();
            old.putInt("Version",1);
            for (String key:new String[]{"Occupations","SiegeCooldowns","PeaceTerms","Truces"}) old.remove(key);
            var registry=fixture.saved(); registry.put("Warfare",old);
            var migrated=KingdomSavedData.load(registry,h.getLevel().registryAccess());
            h.assertTrue(migrated.warfare.available()&&migrated.warfare.occupation(city.id())==null
                    &&migrated.warfare.records().size()==1,"Historical win does not establish occupation or transfer sovereignty");
            old.putInt("Version",99); old.putString("Unknown","retained");
            var unsupported=KingdomSavedData.load(registry,h.getLevel().registryAccess());
            h.assertTrue(!unsupported.warfare.available()&&unsupported.warfare.save().equals(old),
                    "Unknown Warfare version is retained");
        }
        h.succeed();
    }

    @GameTest(template=EMPTY_STRUCTURE,batch="warfare")
    public void occupationRatificationSurvivesReloadAndPreservesMunicipality(GameTestHelper h) throws Exception {
        try (var fixture=new CitizenshipTests.Fixture(h,false)) {
            var attackerPlayer=fixture.player(); var defenderPlayer=fixture.player();
            var attacker=state(fixture,attackerPlayer); var defender=state(fixture,defenderPlayer);
            var owner=fixture.player(); var citizen=fixture.player();
            var city=fixture.city(owner);
            fixture.data.affiliate(city,defender.id());
            fixture.data.addCitizen(city.id(),citizen.getUUID());
            var diplomacy=fixture.kingdoms.diplomacy();
            diplomacy.act(attackerPlayer,interstate(InterstatePayloads.Action.DECLARE_WAR,attacker.id(),defender.id(),null,null));
            var pair=new DiplomacyData.Pair(attacker.id(),defender.id());
            var war=fixture.data.diplomacy.get(pair).war();
            var occupied=victory(attacker,defender,city,war.id());
            fixture.data.warfare.recordOutcome(occupied);
            h.assertTrue(fixture.data.settlement(city.id()).sovereign().equals(defender.id()),"Occupation leaves legal sovereignty in place");
            var offer=new Request(2,Action.OFFER_CESSION,Tab.OCCUPATIONS,0,attacker.id(),city.id(),war.id(),occupied.id(),occupied.revision());
            var proposal=fixture.kingdoms.warfare().handle(attackerPlayer,offer);
            h.assertTrue(proposal.success(),"Occupied non-capital can be offered for cession: "+proposal.result());
            var reloaded=KingdomSavedData.load(fixture.saved(),h.getLevel().registryAccess());
            var service=new KingdomService(h.getLevel().getServer(),reloaded);
            var entry=reloaded.diplomacy.get(pair);
            var acceptance=interstate(InterstatePayloads.Action.ACCEPT,defender.id(),attacker.id(),entry.revision(),entry.invitation().id());
            try {
                service.diplomacy().act(defenderPlayer,acceptance);
                throw new AssertionError("A cession cannot be accepted without the warfare review route");
            } catch (DiplomacyService.Failure expected) {
                h.assertTrue(expected.translationKey().endsWith("review_warfare"),"Generic acceptance must preserve the terms");
            }
            var request=new Request(3,Action.ACCEPT_PEACE,Tab.PEACE,0,defender.id(),city.id(),war.id(),entry.invitation().id(),entry.revision());
            var result=service.warfare().handle(defenderPlayer,request);
            h.assertTrue(result.success(),"Authoritative acceptance succeeds after reload: "+result.result());
            h.assertTrue(!service.warfare().handle(defenderPlayer,request).success(),"Stale ratification cannot execute twice");
            var after=reloaded.settlement(city.id());
            h.assertTrue(after.equals(city.withSovereign(attacker.id()))&&reloaded.isCitizen(city.id(),citizen.getUUID())
                    &&reloaded.claimOwner(ClaimPos.at(city.dimension(),city.obeliskPos())).equals(city.id()),"UUID, anchor, claims, municipal roles and ownership survive");
            h.assertTrue(reloaded.warfare.occupation(city.id())==null&&reloaded.diplomacy.get(pair).war()==null
                    &&reloaded.warfare.truceUntil(pair)>System.currentTimeMillis(),"One saved result removes occupation and ends the war with a truce");
            try {
                reloaded.validatePeaceTransfer(reloaded.settlement(defender.capitalSettlementId()),attacker.id());
                throw new AssertionError("A capital cannot be ceded by this treaty");
            } catch (FoundingException expected) {
                h.assertTrue(expected.translationKey().equals(new FoundingException(FoundingException.Reason.CITY_IS_CAPITAL).translationKey()),"Capital rule applies");
            }
        }
        h.succeed();
    }

    @GameTest(template=EMPTY_STRUCTURE,batch="warfare")
    public void independentCityCanDefendAndCapitulate(GameTestHelper h) throws Exception {
        try (var fixture=new CitizenshipTests.Fixture(h,false)) {
            var attackerPlayer=fixture.player(); var mayor=fixture.player(); var citizen=fixture.player();
            var attacker=state(fixture,attackerPlayer);
            var city=fixture.city(mayor);
            fixture.data.addCitizen(city.id(),citizen.getUUID());
            var directory=fixture.kingdoms.diplomacy().browse(attackerPlayer,new InterstatePayloads.Browse(1,
                    InterstatePayloads.Tab.KINGDOMS,0,"citizen",InterstatePayloads.Filter.INDEPENDENT_CITIES,null));
            h.assertTrue(directory.matches()==1&&directory.entries().getFirst().kingdom().equals(city.id()),"Server filters independent city polities");
            var focus=fixture.kingdoms.diplomacy().browse(attackerPlayer,new InterstatePayloads.Browse(2,
                    InterstatePayloads.Tab.KINGDOMS,0,"",InterstatePayloads.Filter.ALL,city.id()));
            h.assertTrue(focus.matches()==1&&focus.entries().getFirst().kingdom().equals(city.id()),"Map opens the exact rival polity");
            var declare=new Request(2,Action.DECLARE_CONQUEST,Tab.DECLARATION,0,attacker.id(),city.id(),city.id(),null,null);
            var result=fixture.kingdoms.warfare().handle(attackerPlayer,declare);
            h.assertTrue(result.success(),"Independent city subjugation can be declared: "+result.result());
            var plan=fixture.data.warfare.active(city.id());
            h.assertTrue(plan.objective()==Objective.SUBJUGATE_CITY,"Independent city has a distinct war goal");
            var occupied=plan.update(State.ATTACKER_VICTORY,plan.startedAt(),plan.startedAt()+600000,plan.startedAt()+5000,
                    plan.captureSeconds(),0,true);
            fixture.data.warfare.recordOutcome(occupied);
            var reloaded=KingdomSavedData.load(fixture.saved(),h.getLevel().registryAccess());
            var service=new KingdomService(h.getLevel().getServer(),reloaded);
            var end=new Request(3,Action.CAPITULATE,Tab.OCCUPATIONS,0,city.id(),city.id(),plan.war(),plan.id(),occupied.revision());
            h.assertTrue(!service.warfare().handle(citizen,end).success(),"A resident cannot capitulate for the municipality");
            h.assertTrue(service.warfare().handle(mayor,end).success(),"Mayor can capitulate after reload");
            h.assertTrue(reloaded.settlement(city.id()).equals(city.withSovereign(attacker.id()))
                    &&reloaded.polity(city.id())==null&&reloaded.warfare.occupation(city.id())==null,"Cession keeps the city, ends its independent relations and removes occupation");
        }
        h.succeed();
    }

    @GameTest(template=EMPTY_STRUCTURE,batch="warfare")
    public void invalidCityBlocksTheEntireMultiCityTreaty(GameTestHelper h) throws Exception {
        try (var fixture=new CitizenshipTests.Fixture(h,false)) {
            var attackerPlayer=fixture.player(); var defenderPlayer=fixture.player();
            var attacker=state(fixture,attackerPlayer); var defender=state(fixture,defenderPlayer);
            var first=fixture.city(fixture.player()); var secondOwner=fixture.player(); var second=fixture.city(secondOwner);
            fixture.data.affiliate(first,defender.id()); fixture.data.affiliate(second,defender.id());
            var service=fixture.kingdoms.warfare();
            fixture.kingdoms.diplomacy().act(attackerPlayer,interstate(InterstatePayloads.Action.DECLARE_WAR,attacker.id(),defender.id(),null,null));
            var pair=new DiplomacyData.Pair(attacker.id(),defender.id());
            var war=fixture.data.diplomacy.get(pair).war();
            fixture.data.warfare.recordOutcome(victory(attacker,defender,first,war.id()));
            fixture.data.warfare.recordOutcome(victory(attacker,defender,second,war.id()));
            var preview=service.handle(attackerPlayer,new Request(2,Action.VIEW,Tab.PEACE,0,null,null,null,null,null)).entries().getFirst();
            h.assertTrue(preview.cessions().cities().size()==2,"Both eligible occupations appear in the preview");
            var offer=new Request(3,Action.OFFER_BATCH_CESSION,Tab.PEACE,0,attacker.id(),null,war.id(),preview.cessions().revision(),preview.revision());
            h.assertTrue(service.handle(attackerPlayer,offer).success(),"Both occupations can be offered in one treaty");
            var reloaded=KingdomSavedData.load(fixture.saved(),h.getLevel().registryAccess());
            var afterReload=new KingdomService(h.getLevel().getServer(),reloaded).warfare();
            var persisted=reloaded.diplomacy.get(pair);
            reloaded.transferRuler(defender.id(),secondOwner.getUUID());
            var accept=new Request(4,Action.ACCEPT_PEACE,Tab.PEACE,0,defender.id(),null,war.id(),persisted.invitation().id(),persisted.revision());
            h.assertTrue(!afterReload.handle(secondOwner,accept).success(),"A city that now holds the ruler cannot be transferred");
            h.assertTrue(reloaded.settlement(first.id()).sovereign().equals(defender.id())
                    &&reloaded.settlement(second.id()).sovereign().equals(defender.id())&&reloaded.warfare.occupations().size()==2,
                    "Neither city moves when any condition fails");
            reloaded.transferRuler(defender.id(),defenderPlayer.getUUID());
            h.assertTrue(afterReload.handle(defenderPlayer,accept).success(),"Both transfers succeed once eligibility is restored");
            h.assertTrue(reloaded.settlement(first.id()).sovereign().equals(attacker.id())
                    &&reloaded.settlement(second.id()).sovereign().equals(attacker.id())&&reloaded.warfare.occupations().isEmpty(),
                    "Both cities, war and occupation commit together");
        }
        h.succeed();
    }

    private static Kingdom state(CitizenshipTests.Fixture fixture,net.minecraft.server.level.ServerPlayer ruler) throws Exception {
        var state=fixture.kingdom(ruler);
        fixture.data.add(state);
        return state;
    }

    private static InterstatePayloads.Request interstate(InterstatePayloads.Action action,UUID own,UUID other,UUID revision,UUID offer) {
        return new InterstatePayloads.Request(1,action,InterstatePayloads.Tab.KINGDOMS,0,own,other,revision,offer);
    }

    private static ObjectiveRecord victory(Kingdom attacker,Kingdom defender,Settlement city,UUID war) {
        long now=System.currentTimeMillis();
        return new ObjectiveRecord(UUID.randomUUID(),UUID.randomUUID(),war,attacker.id(),defender.id(),city.id(),city.ownerId(),
                city.obeliskId(),city.dimension().location().toString(),city.obeliskPos(),Objective.CAPTURE_CITY,State.ATTACKER_VICTORY,
                now-120_000,now-90_000,now+90_000,now,30,30,30,0,true);
    }
}
