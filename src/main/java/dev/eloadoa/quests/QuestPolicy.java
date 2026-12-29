package dev.eloadoa.quests;

/** Shared pure predicates for entry checks; game events are still server-side. */
final class QuestPolicy {
    private QuestPolicy(){}
    static boolean eligible(boolean online,boolean dead,boolean flying,boolean survival,boolean allowedWorld,boolean use,boolean earn){
        return online&&!dead&&!flying&&survival&&allowedWorld&&use&&earn;
    }
    static boolean menuAction(boolean owner,boolean permission,int rawSlot,int topSize,boolean normalClick){
        return owner&&permission&&rawSlot>=0&&rawSlot<topSize&&normalClick;
    }
    static boolean cooldown(Long prior,long now,long interval){return prior==null||now-prior>=interval;}
}
