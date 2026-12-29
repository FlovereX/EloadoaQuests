package dev.eloadoa.quests;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.*;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.*;
import org.bukkit.inventory.*;
import java.util.*;
import static dev.eloadoa.quests.QuestState.*;

final class QuestMenu {
    enum Page {DAILY,WEEKLY,LIFETIME}
    private final EloadoaQuests plugin;
    private static final int[] OBJECTIVE_SLOTS={20,21,22,23,24};
    static final class Holder implements InventoryHolder {
        final UUID owner;final Page page;private final Inventory inventory;
        Holder(UUID owner,Page page){
            this.owner=owner;this.page=page;
            inventory=Bukkit.createInventory(this,45,Component.text("Eloadoa | Quest Journal",NamedTextColor.DARK_GREEN));
        }
        @Override public Inventory getInventory(){return inventory;}
    }
    QuestMenu(EloadoaQuests plugin){this.plugin=plugin;}
    boolean isOpen(Player p){return p.getOpenInventory().getTopInventory().getHolder() instanceof Holder h && h.owner.equals(p.getUniqueId());}
    void open(Player p,Page page){
        if(!p.hasPermission(EloadoaQuests.USE))return;
        Holder holder=new Holder(p.getUniqueId(),page);
        render(holder,plugin.ensure(p),p);
        p.openInventory(holder.inventory);
    }
    void refresh(Player p,QuestState state){
        if(!(p.getOpenInventory().getTopInventory().getHolder() instanceof Holder h)||!h.owner.equals(p.getUniqueId()))return;
        if(!p.hasPermission(EloadoaQuests.USE)){
            p.closeInventory();return;
        }
        render(h,state,p);
    }
    void click(InventoryClickEvent e){
        Inventory top=e.getView().getTopInventory();
        if(!(top.getHolder() instanceof Holder h))return;
        e.setCancelled(true);
        if(!(e.getWhoClicked() instanceof Player p)||!QuestPolicy.menuAction(p.getUniqueId().equals(h.owner),p.hasPermission(EloadoaQuests.USE),e.getRawSlot(),top.getSize(),e.getClick()==ClickType.LEFT||e.getClick()==ClickType.RIGHT))return;
        int slot=e.getRawSlot();
        Bukkit.getScheduler().runTask(plugin,()->{
            if(!p.isOnline()||p.getOpenInventory().getTopInventory().getHolder()!=h||!p.hasPermission(EloadoaQuests.USE))return;
            switch(slot){
                case 10->open(p,Page.DAILY);
                case 13->open(p,Page.WEEKLY);
                case 16->open(p,Page.LIFETIME);
                case 30->{if(plugin.enabled("EloadoaCore")){p.closeInventory();p.performCommand("eloadoacore:profile");}}
                case 32->{if(plugin.enabled("EloadoaGuilds")){p.closeInventory();p.performCommand("eloadoaguilds:guild progress");}}
                case 34->{if(plugin.enabled("Skript")){p.closeInventory();p.performCommand("project");}}
                case 40->{p.closeInventory();}
                default->{}
            }
        });
    }
    private void render(Holder h,QuestState state,Player p){
        Inventory inv=h.inventory;
        ItemStack pane=item(Material.GRAY_STAINED_GLASS_PANE,Component.text(" "),List.of());
        for(int i=0;i<inv.getSize();i++)inv.setItem(i,pane);
        boolean unavailable=state==null||state.future(today());
        if(unavailable)inv.setItem(4,item(Material.BARRIER,text("Progress unavailable",NamedTextColor.RED),List.of(text(state==null?"Contact staff if this persists.":"Server calendar moved backwards; progress paused.",NamedTextColor.GRAY))));
        else inv.setItem(4,item(Material.WRITTEN_BOOK,text("Your Quest Journal",NamedTextColor.GOLD),List.of(
                text("Badge: "+state.badge().label,NamedTextColor.AQUA),text("Quest points: "+state.points,NamedTextColor.YELLOW),
                text("Cosmetic progression only",NamedTextColor.GRAY),
                text(plugin.eligible(p)?"Progress enabled in this world":"View only right now",plugin.eligible(p)?NamedTextColor.GREEN:NamedTextColor.GRAY))));
        tab(inv,10,"Daily",Page.DAILY,h.page,Material.CLOCK);
        tab(inv,13,"Weekly",Page.WEEKLY,h.page,Material.RECOVERY_COMPASS);
        tab(inv,16,"Lifetime",Page.LIFETIME,h.page,Material.NETHER_STAR);
        if(!unavailable){
            if(h.page==Page.LIFETIME){
                int i=0;
                for(Badge badge:Badge.values()){
                    boolean unlocked=state.points>=badge.threshold;
                    inv.setItem(OBJECTIVE_SLOTS[i++],item(unlocked?Material.NETHER_STAR:Material.GRAY_DYE,
                            text(badge.label,unlocked?NamedTextColor.GOLD:NamedTextColor.GRAY),
                            List.of(text(unlocked?"Unlocked":"Unlocks at "+badge.threshold+" quest points",unlocked?NamedTextColor.GREEN:NamedTextColor.YELLOW))));
                }
                inv.setItem(28,item(Material.BOOK,text("Lifetime completions",NamedTextColor.AQUA),
                        List.of(text("Daily: "+state.dailyTotal,NamedTextColor.WHITE),text("Weekly: "+state.weeklyTotal,NamedTextColor.WHITE),text("Points: "+state.points,NamedTextColor.GOLD))));
            }else{
                Period period=h.page==Page.DAILY?state.daily:state.weekly;
                int i=0;for(Objective o:Objective.values())inv.setItem(OBJECTIVE_SLOTS[i++],objective(period,o));
                var end=(h.page==Page.DAILY?period.start().plusDays(1):period.start().plusWeeks(1)).atStartOfDay(ZONE);
                inv.setItem(28,item(Material.CLOCK,text("Period progress",NamedTextColor.AQUA),List.of(
                        text(period.completed()+" / "+period.enabled()+" completed",NamedTextColor.WHITE),
                        text("Resets "+end.toLocalDate()+" 00:00 Eastern",NamedTextColor.GRAY),
                        text("Completing a quest awards "+period.rules().reward()+" points",NamedTextColor.YELLOW))));
            }
        }
        inv.setItem(30,link(Material.COMPASS,"Network profile",plugin.enabled("EloadoaCore")));
        inv.setItem(32,link(Material.SHIELD,"Guild progress",plugin.enabled("EloadoaGuilds")));
        inv.setItem(34,link(Material.IRON_PICKAXE,"Community Foreman",plugin.enabled("Skript")));
        inv.setItem(40,item(Material.BARRIER,text("Close",NamedTextColor.RED),List.of()));
    }
    private ItemStack objective(Period p,Objective o){
        Material icon=switch(o){
            case ACTIVE->Material.CLOCK;case BIOMES->Material.COMPASS;case FISH->Material.FISHING_ROD;
            case HOSTILE->Material.IRON_SWORD;case FOREMAN->Material.BRICKS;
        };
        int target=p.rules().target(o),current=p.count(o);
        String explanation=switch(o){
            case ACTIVE->"Play actively in survival";
            case BIOMES->"Sample different biomes during active play";
            case FISH->"Catch actual fish with a fishing rod";
            case HOSTILE->"Defeat naturally spawned hostile mobs";
            case FOREMAN->"Donate accepted materials with /donate";
        };
        List<Component> lore=new ArrayList<>();lore.add(text(explanation,NamedTextColor.GRAY));
        if(target==0){lore.add(text("Disabled for this period",NamedTextColor.GRAY));icon=Material.GRAY_DYE;}
        else{
            lore.add(bar(current,target));lore.add(text(current+" / "+target,NamedTextColor.WHITE));
            if(p.complete(o))lore.add(text("Completed • points awarded",NamedTextColor.GREEN));
            else if(o==Objective.FOREMAN&&!plugin.foremanAvailable())lore.add(text("Foreman integration unavailable",NamedTextColor.RED));
            else lore.add(text("Reward: "+p.rules().reward()+" quest points",NamedTextColor.YELLOW));
        }
        return item(icon,text(o.label,p.complete(o)?NamedTextColor.GREEN:NamedTextColor.GOLD),lore);
    }
    private static Component bar(int current,int target){
        int filled=(int)((long)current*10/target);
        return text("■".repeat(filled),NamedTextColor.GREEN).append(text("■".repeat(10-filled),NamedTextColor.DARK_GRAY));
    }
    private static void tab(Inventory inv,int slot,String label,Page tab,Page current,Material icon){
        inv.setItem(slot,item(icon,text(label,tab==current?NamedTextColor.GREEN:NamedTextColor.GOLD),
                List.of(text(tab==current?"Selected":"Click to open",NamedTextColor.GRAY))));
    }
    private static ItemStack link(Material material,String name,boolean available){
        return item(available?material:Material.GRAY_DYE,text(name,available?NamedTextColor.AQUA:NamedTextColor.GRAY),
                List.of(text(available?"Open existing menu":"Integration unavailable",NamedTextColor.GRAY)));
    }
    private static Component text(String value,NamedTextColor color){return Component.text(value,color).decoration(TextDecoration.ITALIC,false);}
    private static ItemStack item(Material material,Component name,List<Component> lore){
        ItemStack stack=new ItemStack(material);var meta=stack.getItemMeta();meta.displayName(name.decoration(TextDecoration.ITALIC,false));meta.lore(lore);stack.setItemMeta(meta);return stack;
    }
}
