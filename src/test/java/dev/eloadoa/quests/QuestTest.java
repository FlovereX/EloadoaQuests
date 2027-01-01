package dev.eloadoa.quests;

import java.io.*;
import java.nio.file.*;
import java.time.*;
import java.util.*;
import static dev.eloadoa.quests.QuestState.*;

public final class QuestTest {
    private static int checks;
    private static final LocalDate MON=LocalDate.of(2026,12,28);
    private static final Rules DAILY=rules(2,2,2,2,4,5);
    private static final Rules WEEKLY=rules(3,3,3,3,8,20);
    private static final UUID A=UUID.fromString("00000000-0000-4000-8000-000000000001"),B=UUID.fromString("00000000-0000-4000-8000-000000000002");
    private static Rules rules(int active,int biomes,int fish,int hostile,int foreman,int reward){
        return new Rules(Map.of(Objective.ACTIVE,active,Objective.BIOMES,biomes,Objective.FISH,fish,Objective.HOSTILE,hostile,Objective.FOREMAN,foreman),reward);
    }
    private static void check(boolean condition,String description){checks++;if(!condition)throw new AssertionError(description);}
    private static void equal(Object actual,Object expected,String description){check(Objects.equals(actual,expected),description+" expected "+expected+" got "+actual);}
    @FunctionalInterface interface Throwing{void run()throws Exception;}
    private static void rejects(Class<? extends Throwable> type,Throwing f,String description)throws Exception{
        try{f.run();}catch(Throwable ex){check(type.isInstance(ex),description+": wrong exception "+ex);return;}
        throw new AssertionError(description+": expected rejection");
    }
    public static void main(String[] args)throws Exception{
        periods();progress();rulesAndBadges();activity();donations();policy();persistence();atomicLedger();
        PluginTest.run();
        System.out.println("EloadoaQuests: "+checks+" standalone checks passed.");
    }
    private static QuestState.Update credit(QuestState s,LocalDate date,Objective o,long amount){
        return s.credit(date,DAILY,WEEKLY,Map.of(o,amount),null);
    }
    private static void periods(){
        equal(weekStart(MON),MON,"Monday");
        equal(weekStart(MON.plusDays(6)),MON,"Sunday in same week");
        equal(weekStart(MON.plusWeeks(1)),MON.plusWeeks(1),"next week");
        equal(Instant.parse("2026-12-29T04:59:59Z").atZone(ZONE).toLocalDate(),MON,"still Monday Eastern");
        equal(Instant.parse("2026-12-29T05:00:00Z").atZone(ZONE).toLocalDate(),MON.plusDays(1),"midnight Eastern");
        equal(Instant.parse("2027-07-05T04:00:00Z").atZone(ZONE).toLocalDate(),LocalDate.of(2027,7,5),"summer DST Eastern");
        QuestState empty=QuestState.empty(MON,DAILY,WEEKLY);
        QuestState s=credit(empty,MON,Objective.ACTIVE,2).state();
        equal(s.points,5L,"daily award");
        QuestState tue=s.rollover(MON.plusDays(1),DAILY,WEEKLY);
        equal(tue.daily.count(Objective.ACTIVE),0,"reset daily");
        equal(tue.weekly.count(Objective.ACTIVE),2,"keep weekly");
        equal(tue.points,5L,"points persist");
        equal(tue.dailyTotal,1L,"lifetime daily persists");
        QuestState next=credit(tue,MON.plusDays(1),Objective.ACTIVE,1).state();
        equal(next.points,25L,"weekly award on next day");
        equal(next.weeklyTotal,1L,"weekly count");
        var rollback=credit(next,MON,Objective.ACTIVE,2);
        check(rollback.state()==next&&rollback.completions().isEmpty(),"clock rollback blocked");
        QuestState monday=next.rollover(MON.plusWeeks(1),DAILY,WEEKLY);
        equal(monday.daily.completed(),0,"new daily");
        equal(monday.weekly.completed(),0,"new weekly");
        equal(monday.points,25L,"lifetime retained");
        equal(monday.weeklyTotal,1L,"weekly lifetime retained");
        QuestState gap=monday.rollover(MON.plusWeeks(8),DAILY,WEEKLY);
        equal(gap.points,25L,"no rewards for missed dates");
        equal(gap.daily.start(),MON.plusWeeks(8),"skip to current day");
    }
    private static void progress()throws Exception{
        QuestState initial=QuestState.empty(MON,DAILY,WEEKLY);
        var a=credit(initial,MON,Objective.FOREMAN,Long.MAX_VALUE);
        equal(a.state().daily.count(Objective.FOREMAN),4,"daily capped");
        equal(a.state().weekly.count(Objective.FOREMAN),8,"weekly capped without overflow");
        equal(a.completions().size(),2,"simultaneous completions");
        equal(a.state().points,25L,"both rewards once");
        var repeat=credit(a.state(),MON,Objective.FOREMAN,999);
        check(repeat.state()==a.state()&&repeat.completions().isEmpty(),"no repeat award");
        rejects(IllegalArgumentException.class,()->credit(initial,MON,Objective.ACTIVE,0),"zero amount rejected");
        rejects(IllegalArgumentException.class,()->credit(initial,MON,Objective.ACTIVE,-1),"negative rejected");
        rejects(IllegalArgumentException.class,()->credit(initial,MON,Objective.BIOMES,1),"biome cannot be incremented by amount");
        QuestState b=initial.credit(MON,DAILY,WEEKLY,Map.of(Objective.ACTIVE,1L),"minecraft:plains").state();
        equal(b.daily.count(Objective.ACTIVE),1,"active credit");
        equal(b.daily.count(Objective.BIOMES),1,"first biome");
        equal(b.weekly.count(Objective.BIOMES),1,"weekly first biome");
        QuestState same=b.credit(MON,DAILY,WEEKLY,Map.of(),"minecraft:plains").state();
        check(same==b,"duplicate biome ignored");
        QuestState completed=same.credit(MON,DAILY,WEEKLY,Map.of(),"minecraft:grove").state();
        equal(completed.points,5L,"biome award");
        equal(completed.daily.biomes().size(),2,"daily unique keys");
        QuestState more=completed.credit(MON,DAILY,WEEKLY,Map.of(),"minecraft:forest").state();
        equal(more.weekly.count(Objective.BIOMES),3,"weekly unique");
        equal(more.daily.biomes().size(),2,"daily set remains bounded");
        equal(more.points,25L,"weekly biome award");
        QuestState invalid=more.credit(MON,DAILY,WEEKLY,Map.of(),"bad,key").state();
        check(invalid==more,"invalid biome ignored");
        QuestState tomorrow=more.credit(MON.plusDays(1),DAILY,WEEKLY,Map.of(),"minecraft:plains").state();
        equal(tomorrow.daily.count(Objective.BIOMES),1,"daily distinct reset");
        equal(tomorrow.weekly.count(Objective.BIOMES),3,"weekly unchanged");
        var another=initial.credit(MON,DAILY,WEEKLY,Map.of(Objective.FISH,3L,Objective.HOSTILE,3L),null);
        equal(another.completions().size(),4,"four distinct awards");
        equal(another.state().points,50L,"points sum");
        equal(another.state().badge(),Badge.PATHFINDER,"badge threshold");
        equal(another.state().daily.completed(),2,"daily completed count");
        equal(another.state().weekly.completed(),2,"weekly completed count");
    }
    private static void rulesAndBadges()throws Exception{
        Rules disabled=rules(0,0,0,0,0,1);QuestState s=QuestState.empty(MON,disabled,disabled);
        var u=s.credit(MON,DAILY,WEEKLY,Map.of(Objective.ACTIVE,100L),"minecraft:plains");
        check(u.state()==s&&u.completions().isEmpty(),"zero targets disabled and no payout");
        equal(s.daily.enabled(),0,"no enabled quests");
        QuestState base=QuestState.empty(MON,DAILY,WEEKLY);
        Rules changed=rules(1,1,1,1,1,100);
        QuestState x=base.credit(MON,changed,changed,Map.of(Objective.ACTIVE,1L),null).state();
        equal(x.daily.rules(),DAILY,"target snapshot");
        equal(x.points,0L,"no mid-period reward change");
        x=x.credit(MON.plusDays(1),changed,changed,Map.of(Objective.ACTIVE,1L),null).state();
        equal(x.daily.rules(),changed,"changed daily on new day");
        equal(x.weekly.rules(),WEEKLY,"weekly target still previous");
        equal(x.points,100L,"changed daily points");
        rejects(IllegalArgumentException.class,()->rules(-1,1,1,1,1,1),"negative target");
        rejects(IllegalArgumentException.class,()->rules(1,129,1,1,1,1),"biome cap");
        rejects(IllegalArgumentException.class,()->rules(1,1,1,1,1,0),"zero reward invalid");
        for(Badge badge:Badge.values()){
            QuestState state=new QuestState(base.daily,base.weekly,badge.threshold,0,0);
            equal(state.badge(),badge,"badge exact threshold "+badge.label);
        }
        rejects(IllegalArgumentException.class,()->new QuestState(base.daily,base.weekly,-1,0,0),"negative points");
        rejects(IllegalArgumentException.class,()->new QuestState(base.daily,base.weekly,0,1,0),"impossible total");
        rejects(IllegalArgumentException.class,()->new QuestState(base.daily,QuestState.Period.empty(MON.minusWeeks(1),WEEKLY),0,0,0),"inconsistent week");
    }
    private static void activity(){
        ActivityTracker t=new ActivityTracker();UUID w=UUID.randomUUID(),w2=UUID.randomUUID();
        t.mark(A,500);check(!t.sample(A,w,MON,60000),"first baseline");
        check(!t.sample(A,w,MON,120000),"AFK no credit");
        t.mark(A,120001);check(t.sample(A,w,MON,180000),"valid minute");
        t.mark(A,180001);check(!t.sample(A,w,MON,200000),"short interval");
        t.mark(A,200001);check(!t.sample(A,w,MON,300000),"long interval no catchup");
        t.mark(A,300001);check(!t.sample(A,w2,MON,360000),"world change");
        t.mark(A,360001);check(!t.sample(A,w2,MON.plusDays(1),420000),"midnight no cross-day activity");
        t.mark(A,420001);t.reset(A);check(!t.sample(A,w2,MON.plusDays(1),480000),"teleport/reset");
        t.mark(A,480001);check(!t.sample(B,w2,MON.plusDays(1),540000),"player isolation");
        check(t.sample(A,w2,MON.plusDays(1),540000),"correct player gets credit");
        t.mark(A,600001);check(!t.sample(A,w2,MON.plusDays(1),600000),"future timestamp not credited");
        t.clear();check(!t.sample(A,w2,MON.plusDays(1),660000),"restart baseline");
    }
    private static void donations()throws Exception{
        Map<UUID,QuestState> disk=new HashMap<>();
        QuestLedger.Storage store=new QuestLedger.Storage(){
            public QuestState load(UUID id){return disk.get(id);}
            public void save(UUID id,QuestState s){disk.put(id,s);}
        };
        QuestLedger ledger=new QuestLedger(store,DAILY,WEEKLY);UUID one=UUID.randomUUID(),two=UUID.randomUUID();
        equal(ledger.donate(A,MON,3,one).orElseThrow().state().daily.count(Objective.FOREMAN),3,"donation counts");
        check(ledger.donate(A,MON,3,one).isEmpty(),"same ID refused");
        check(ledger.donate(A,MON.plusDays(1),3,one).isEmpty(),"same ID refused on the next day");
        check(ledger.donate(A,MON.plusWeeks(1),3,one).isEmpty(),"same ID refused in the next week");
        equal(disk.get(A).daily.count(Objective.FOREMAN),3,"refused IDs change nothing");
        var full=ledger.donate(A,MON,99,two).orElseThrow();
        equal(full.completions().size(),2,"one award per period");
        UUID spare=UUID.randomUUID();
        equal(ledger.donate(A,MON,5,spare).orElseThrow().completions().size(),0,"finished quests are not paid again");
        check(new QuestLedger(store,DAILY,WEEKLY).donate(A,MON.plusDays(1),5,spare).isEmpty(),"an ID used on finished quests cannot count the next day");
        equal(ledger.donate(B,MON,2,UUID.randomUUID()).orElseThrow().state().daily.count(Objective.FOREMAN),2,"players are separate");
        var other=ledger.credit(A,MON.plusDays(1),Map.of(Objective.FISH,1L),null);
        check(ledger.donate(A,MON.plusDays(1),5,two).isEmpty()&&other.state().daily.count(Objective.FISH)==1,"IDs survive other progress and rollover");
    }
    private static void policy(){
        check(QuestPolicy.eligible(true,false,false,true,true,true,true),"normal survival");
        check(!QuestPolicy.eligible(false,false,false,true,true,true,true),"offline");
        check(!QuestPolicy.eligible(true,true,false,true,true,true,true),"dead");
        check(!QuestPolicy.eligible(true,false,true,true,true,true,true),"flying");
        check(!QuestPolicy.eligible(true,false,false,false,true,true,true),"creative/adventure/spectator");
        check(!QuestPolicy.eligible(true,false,false,true,false,true,true),"hub or wrong world");
        check(!QuestPolicy.eligible(true,false,false,true,true,false,true),"use denied");
        check(!QuestPolicy.eligible(true,false,false,true,true,true,false),"earn denied");
        check(QuestPolicy.menuAction(true,true,20,45,true),"normal top click");
        check(!QuestPolicy.menuAction(false,true,20,45,true),"other owner");
        check(!QuestPolicy.menuAction(true,false,20,45,true),"permission revoked");
        check(!QuestPolicy.menuAction(true,true,45,45,true),"player inventory");
        check(!QuestPolicy.menuAction(true,true,-999,45,true),"outside click");
        check(!QuestPolicy.menuAction(true,true,20,45,false),"number/shift/other special click");
        check(QuestPolicy.cooldown(null,100,5000),"first event");
        check(!QuestPolicy.cooldown(100L,5099,5000),"event throttle");
        check(QuestPolicy.cooldown(100L,5100,5000),"elapsed");
    }
    private static void persistence()throws Exception{
        Path dir=Files.createTempDirectory("quest-store-test");
        try{
            QuestStore store=new QuestStore(dir);
            equal(store.load(A),null,"missing player no data");
            QuestState state=QuestState.empty(MON,DAILY,WEEKLY).credit(MON,DAILY,WEEKLY,Map.of(Objective.FISH,2L),"minecraft:plains").state();
            store.save(A,state);QuestState reloaded=store.load(A);
            equal(reloaded.points,5L,"persisted points");
            equal(reloaded.daily,state.daily,"persisted daily/rules");
            equal(reloaded.weekly,state.weekly,"persisted weekly/rules");
            equal(reloaded.dailyTotal,1L,"persisted lifetime");
            equal(store.load(B),null,"no other player");
            store.save(A,credit(reloaded,MON,Objective.FISH,9).state());
            equal(store.load(A).points,25L,"atomic replacement");
            try(var files=Files.list(dir)){equal(files.count(),1L,"no temporary files");}
            byte[] intact=Files.readAllBytes(store.path(A));
            Files.write(store.path(B),intact);
            rejects(IOException.class,()->store.load(B),"wrong UUID rejected");
            Properties props=new Properties();try(InputStream in=new ByteArrayInputStream(intact)){props.load(in);}
            for(var bad:Map.of("schema","99","points","-1","daily.progress.fish","99999","daily.start","broken","weekly.biomes","minecraft:plains,minecraft:plains","donations.recent","broken").entrySet()){
                Properties invalid=new Properties();invalid.putAll(props);invalid.setProperty(bad.getKey(),bad.getValue());
                try(OutputStream out=Files.newOutputStream(store.path(A))){invalid.store(out,"invalid");}
                byte[] bytes=Files.readAllBytes(store.path(A));
                rejects(IOException.class,()->store.load(A),"corrupt "+bad.getKey());
                check(Arrays.equals(bytes,Files.readAllBytes(store.path(A))),"corrupt data retained");
            }
            Files.write(store.path(A),new byte[65537]);
            rejects(IOException.class,()->store.load(A),"oversized state");
            Files.write(store.path(A),intact);
            equal(store.load(A).points,25L,"restored file readable");
        }finally{try(var paths=Files.walk(dir)){for(Path p:paths.sorted(Comparator.reverseOrder()).toList())Files.delete(p);}}
    }
    private static void atomicLedger()throws Exception{
        class MemoryStore implements QuestLedger.Storage {
            final Map<UUID,QuestState> persisted=new HashMap<>();boolean fail;
            public QuestState load(UUID id){return persisted.get(id);}
            public void save(UUID id,QuestState s)throws IOException{if(fail)throw new IOException("simulated disk failure");persisted.put(id,s);}
        }
        MemoryStore store=new MemoryStore();QuestLedger ledger=new QuestLedger(store,DAILY,WEEKLY);
        QuestState before=ledger.ensure(A,MON);store.fail=true;
        rejects(IOException.class,()->ledger.credit(A,MON,Map.of(Objective.FISH,3L),null),"failed commit");
        check(ledger.cached(A)==before&&store.persisted.get(A)==before,"no publish after failed save");
        store.fail=false;
        var success=ledger.credit(A,MON,Map.of(Objective.FISH,3L),null);
        equal(success.state().points,25L,"successful retry");
        equal(success.completions().size(),2,"one award per period");
        ledger.evict(A);check(ledger.cached(A)==null,"offline snapshot unavailable");
        QuestLedger restart=new QuestLedger(store,DAILY,WEEKLY);
        var noDuplicate=restart.credit(A,MON,Map.of(Objective.FISH,3L),null);
        equal(noDuplicate.completions().size(),0,"restart no duplicate");
        equal(noDuplicate.state().points,25L,"restart retained points");
        store.fail=true;
        rejects(IOException.class,()->restart.ensure(A,MON.plusDays(1)),"failed rollover");
        equal(restart.cached(A).daily.start(),MON,"old period retained");
        check(restart.cached(B)==null,"other player uninitialized");
        rejects(IOException.class,()->restart.ensure(B,MON),"failed new player save");
        check(restart.cached(B)==null,"no fabricated state on failed new file");
    }
}
