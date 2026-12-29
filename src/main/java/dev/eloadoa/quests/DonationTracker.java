package dev.eloadoa.quests;
import java.time.LocalDate;
import java.util.*;

final class DonationTracker {
    record Pending(UUID world,LocalDate day,long before){}
    private final Map<UUID,Pending> pending=new HashMap<>();
    Pending begin(UUID id,UUID world,LocalDate day,long before){
        if(before<0||pending.containsKey(id))return null;
        Pending p=new Pending(world,day,before);pending.put(id,p);return p;
    }
    boolean current(UUID id,Pending p){return pending.get(id)==p;}
    long finish(UUID id,Pending p,UUID world,LocalDate day,long after){
        if(!current(id,p))return 0;
        pending.remove(id);
        if(!p.world().equals(world)||!p.day().equals(day)||after<p.before())return 0;
        return after-p.before();
    }
    void reset(UUID id){pending.remove(id);}
    void clear(){pending.clear();}
}
