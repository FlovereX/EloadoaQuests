package dev.eloadoa.quests;

import java.util.*;
import java.time.LocalDate;

/** Session-only active minute sample, no catch-up credit. All calls are on the server thread. */
final class ActivityTracker {
    private record Sample(UUID world,LocalDate day,long start){}
    private final Map<UUID,Sample> samples=new HashMap<>();
    private final Map<UUID,Long> actions=new HashMap<>();
    void mark(UUID id,long now){actions.put(id,now);}
    boolean sample(UUID id,UUID world,LocalDate day,long now){
        Sample previous=samples.put(id,new Sample(world,day,now));
        Long action=actions.remove(id);
        if(previous==null||!world.equals(previous.world())||!day.equals(previous.day()))return false;
        long elapsed=now-previous.start();
        return elapsed>=55000 && elapsed<=90000 && action!=null && action>previous.start()&&action<=now;
    }
    void reset(UUID id){samples.remove(id);actions.remove(id);}
    void clear(){samples.clear();actions.clear();}
}
