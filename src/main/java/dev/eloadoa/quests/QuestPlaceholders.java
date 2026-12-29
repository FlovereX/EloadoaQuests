package dev.eloadoa.quests;

import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import org.bukkit.OfflinePlayer;
import java.util.Locale;
import java.util.Set;

final class QuestPlaceholders extends PlaceholderExpansion {
    private final QuestLedger ledger;
    private QuestPlaceholders(QuestLedger ledger){this.ledger=ledger;}
    static Runnable install(QuestLedger ledger){QuestPlaceholders x=new QuestPlaceholders(ledger);return x.register()?()->x.unregister():null;}
    @Override public String getIdentifier(){return "eloadoaquests";}
    @Override public String getAuthor(){return "Eloadoa Network";}
    @Override public String getVersion(){return "0.1.0";}
    @Override public boolean persist(){return true;}
    @Override public String onRequest(OfflinePlayer player,String params){
        String key=params.toLowerCase(Locale.ROOT);
        if(!Set.of("points","badge","daily_completed","weekly_completed","daily_total","weekly_total").contains(key))return null;
        QuestState state=player==null?null:ledger.cached(player.getUniqueId());
        if(state==null||state.future(QuestState.today()))return "";
        return switch(key){
            case "points"->Long.toString(state.points);
            case "badge"->state.badge().label;
            case "daily_total"->Long.toString(state.dailyTotal);
            case "weekly_total"->Long.toString(state.weeklyTotal);
            case "daily_completed"->state.daily.start().equals(QuestState.today())?Integer.toString(state.daily.completed()):"";
            case "weekly_completed"->state.weekly.start().equals(QuestState.weekStart(QuestState.today()))?Integer.toString(state.weekly.completed()):"";
            default->null;
        };
    }
}
