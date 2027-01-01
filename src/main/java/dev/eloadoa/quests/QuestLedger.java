package dev.eloadoa.quests;
import java.io.IOException;
import java.time.LocalDate;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import static dev.eloadoa.quests.QuestState.*;

/** Server-thread mutations with immutable, read-only snapshots for async placeholders. */
final class QuestLedger {
    interface Storage {
        QuestState load(UUID id)throws IOException;
        void save(UUID id,QuestState state)throws IOException;
    }
    private final Storage storage;
    private final Rules dailyRules,weeklyRules;
    private final Map<UUID,QuestState> cache=new ConcurrentHashMap<>();
    QuestLedger(Storage storage,Rules daily,Rules weekly){this.storage=storage;dailyRules=daily;weeklyRules=weekly;}
    private QuestState read(UUID id)throws IOException{
        QuestState cached=cache.get(id);return cached!=null?cached:storage.load(id);
    }
    QuestState ensure(UUID id,LocalDate date)throws IOException{
        QuestState prior=read(id);
        QuestState next=prior==null?QuestState.empty(date,dailyRules,weeklyRules):prior.rollover(date,dailyRules,weeklyRules);
        if(prior!=next)storage.save(id,next);
        cache.put(id,next);return next;
    }
    Update credit(UUID id,LocalDate date,Map<Objective,Long> amounts,String biome)throws IOException{
        QuestState prior=read(id),base=prior==null?QuestState.empty(date,dailyRules,weeklyRules):prior;
        Update result=base.credit(date,dailyRules,weeklyRules,amounts,biome);
        if(result.state()!=prior)storage.save(id,result.state());
        cache.put(id,result.state());return result;
    }
    /** Progress and donation ID are one file replacement: a crash keeps both or neither. Failed saves are not retried. */
    Optional<Update> donate(UUID id,LocalDate date,int amount,UUID donation)throws IOException{
        QuestState prior=read(id),base=prior==null?QuestState.empty(date,dailyRules,weeklyRules):prior;
        Optional<Update> result=base.donate(date,dailyRules,weeklyRules,amount,donation);
        if(result.isPresent()){storage.save(id,result.get().state());cache.put(id,result.get().state());}
        return result;
    }
    QuestState cached(UUID id){return cache.get(id);}
    void evict(UUID id){cache.remove(id);}
    void clear(){cache.clear();}
}
