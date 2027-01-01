package dev.eloadoa.quests;

import java.time.*;
import java.time.temporal.TemporalAdjusters;
import java.util.*;
import java.util.regex.Pattern;

final class QuestState {
    static final ZoneId ZONE = ZoneId.of("America/New_York");
    private static final Pattern BIOME_KEY = Pattern.compile("[a-z0-9_.-]+:[a-z0-9_./-]+");
    enum Objective {
        ACTIVE("active-minutes", "Time Well Spent", 10080),
        BIOMES("biomes", "Explorer", 128),
        FISH("fish", "Angler", 10000),
        HOSTILE("hostile-mobs", "Monster Hunter", 10000),
        FOREMAN("foreman", "Community Builder", 1000000);
        final String key, label; final int max;
        Objective(String key, String label, int max) { this.key=key; this.label=label; this.max=max; }
    }
    record Rules(Map<Objective,Integer> targets, int reward) {
        Rules {
            targets=Map.copyOf(targets);
            if(targets.size()!=Objective.values().length || reward<1 || reward>1000) throw new IllegalArgumentException("Invalid quest rules");
            for(Objective o:Objective.values()) {
                Integer t=targets.get(o);
                if(t==null || t<0 || t>o.max) throw new IllegalArgumentException("Invalid target: "+o.key);
            }
        }
        int target(Objective o) { return targets.get(o); }
    }
    record Period(LocalDate start, Rules rules, Map<Objective,Integer> progress, Set<String> biomes) {
        Period {
            Objects.requireNonNull(start); Objects.requireNonNull(rules);
            progress=Map.copyOf(progress); biomes=Set.copyOf(biomes);
            if(progress.size()!=Objective.values().length) throw new IllegalArgumentException("Invalid progress");
            for(Objective o:Objective.values()) {
                Integer n=progress.get(o);
                if(n==null || n<0 || n>rules.target(o)) throw new IllegalArgumentException("Invalid progress: "+o.key);
            }
            if(biomes.size()!=progress.get(Objective.BIOMES) || biomes.stream().anyMatch(k->!validBiome(k))) throw new IllegalArgumentException("Invalid biome history");
        }
        static Period empty(LocalDate date, Rules rules) {
            EnumMap<Objective,Integer> counts=new EnumMap<>(Objective.class);
            for(Objective o:Objective.values()) counts.put(o,0);
            return new Period(date,rules,counts,Set.of());
        }
        int count(Objective o) { return progress.get(o); }
        boolean complete(Objective o) { return rules.target(o)>0 && count(o)==rules.target(o); }
        int completed() { return (int)Arrays.stream(Objective.values()).filter(this::complete).count(); }
        int enabled() { return (int)Arrays.stream(Objective.values()).filter(o->rules.target(o)>0).count(); }
        Period add(Map<Objective,Long> amounts, String biome) {
            EnumMap<Objective,Integer> next=new EnumMap<>(progress);
            Set<String> nextBiomes=biomes;
            for(var entry:amounts.entrySet()){
                Objective o=entry.getKey(); long amount=entry.getValue();
                if(o==Objective.BIOMES || amount<=0) throw new IllegalArgumentException("Invalid credit");
                int remaining=rules.target(o)-count(o);
                if(remaining>0) next.put(o,count(o)+(int)Math.min(amount, remaining));
            }
            if(validBiome(biome) && count(Objective.BIOMES)<rules.target(Objective.BIOMES) && !biomes.contains(biome)){
                Set<String> copy=new HashSet<>(biomes);copy.add(biome);nextBiomes=copy;
                next.put(Objective.BIOMES,count(Objective.BIOMES)+1);
            }
            if(next.equals(progress)) return this;
            return new Period(start,rules,next,nextBiomes);
        }
    }
    final Period daily,weekly;
    final long points, dailyTotal, weeklyTotal;
    /** Newest donation IDs already counted for this player, oldest first. The Foreman script never resends an old one. */
    final List<UUID> donated;
    static final int REMEMBERED=100;
    QuestState(Period daily,Period weekly,long points,long dailyTotal,long weeklyTotal) {
        this(daily,weekly,points,dailyTotal,weeklyTotal,List.of());
    }
    QuestState(Period daily,Period weekly,long points,long dailyTotal,long weeklyTotal,List<UUID> donated) {
        if(!weekly.start().equals(weekStart(daily.start())) || points<0 || dailyTotal<daily.completed() || weeklyTotal<weekly.completed()
                || points<dailyTotal || points-dailyTotal<weeklyTotal) throw new IllegalArgumentException("Invalid quest totals or dates");
        this.daily=daily;this.weekly=weekly;this.points=points;this.dailyTotal=dailyTotal;this.weeklyTotal=weeklyTotal;this.donated=List.copyOf(donated);
    }
    static LocalDate weekStart(LocalDate date){return date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));}
    static LocalDate today(){return LocalDate.now(ZONE);}
    static boolean validBiome(String key){return key!=null && key.length()<=160 && BIOME_KEY.matcher(key).matches();}
    static QuestState empty(LocalDate now, Rules daily,Rules weekly){
        return new QuestState(Period.empty(now,daily),Period.empty(weekStart(now),weekly),0,0,0);
    }
    boolean future(LocalDate date){return date.isBefore(daily.start()) || weekStart(date).isBefore(weekly.start());}
    QuestState rollover(LocalDate date, Rules d, Rules w) {
        if(future(date)) return this;
        Period nextDaily=date.equals(daily.start())?daily:Period.empty(date,d);
        Period nextWeekly=weekStart(date).equals(weekly.start())?weekly:Period.empty(weekStart(date),w);
        return nextDaily==daily&&nextWeekly==weekly?this:new QuestState(nextDaily,nextWeekly,points,dailyTotal,weeklyTotal,donated);
    }
    record Completion(boolean weekly,Objective objective,int points) {}
    record Update(QuestState state,List<Completion> completions) {}
    Update credit(LocalDate date,Rules d,Rules w,Map<Objective,Long> amounts,String biome){
        if(future(date))return new Update(this,List.of());
        QuestState base=rollover(date,d,w);
        Period nd=base.daily.add(amounts,biome), nw=base.weekly.add(amounts,biome);
        if(nd==base.daily&&nw==base.weekly)return new Update(base,List.of());
        List<Completion> done=new ArrayList<>();long newPoints=base.points,dc=base.dailyTotal,wc=base.weeklyTotal;
        for(Objective o:Objective.values()){
            if(nd.complete(o)&&!base.daily.complete(o)){dc=Math.addExact(dc,1);newPoints=Math.addExact(newPoints,nd.rules().reward());done.add(new Completion(false,o,nd.rules().reward()));}
            if(nw.complete(o)&&!base.weekly.complete(o)){wc=Math.addExact(wc,1);newPoints=Math.addExact(newPoints,nw.rules().reward());done.add(new Completion(true,o,nw.rules().reward()));}
        }
        return new Update(new QuestState(nd,nw,newPoints,dc,wc,donated),List.copyOf(done));
    }
    /** Empty if this donation was counted before. The ID is kept even when both quests are already finished. */
    Optional<Update> donate(LocalDate date,Rules d,Rules w,int amount,UUID donation){
        if(donated.contains(donation))return Optional.empty();
        if(future(date))return Optional.of(new Update(this,List.of()));
        Update u=credit(date,d,w,Map.of(Objective.FOREMAN,(long)amount),null);QuestState s=u.state();
        List<UUID> ids=new ArrayList<>(donated);ids.add(donation);
        while(ids.size()>REMEMBERED)ids.removeFirst();
        return Optional.of(new Update(new QuestState(s.daily,s.weekly,s.points,s.dailyTotal,s.weeklyTotal,ids),u.completions()));
    }
    enum Badge {
        NEWCOMER(0,"Newcomer"), PATHFINDER(50,"Pathfinder"), ADVENTURER(150,"Adventurer"),
        VETERAN(400,"Veteran"), CHAMPION(1000,"Champion");
        final long threshold; final String label;
        Badge(long threshold,String label){this.threshold=threshold;this.label=label;}
    }
    Badge badge(){Badge best=Badge.NEWCOMER;for(Badge b:Badge.values())if(points>=b.threshold)best=b;return best;}
}
