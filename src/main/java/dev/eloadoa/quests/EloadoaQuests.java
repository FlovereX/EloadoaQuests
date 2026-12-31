package dev.eloadoa.quests;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.title.Title;
import java.time.Duration;
import org.bukkit.*;
import org.bukkit.command.*;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.block.*;
import org.bukkit.event.entity.*;
import org.bukkit.event.inventory.*;
import org.bukkit.event.player.*;
import org.bukkit.inventory.*;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.java.JavaPlugin;
import java.io.IOException;
import java.time.LocalDate;
import java.util.*;
import java.util.logging.Level;
import static dev.eloadoa.quests.QuestState.*;

public final class EloadoaQuests extends JavaPlugin implements Listener,CommandExecutor,TabCompleter {
    static final String USE="eloadoa.quests.use", EARN="eloadoa.quests.earn";
    private Set<String> worlds;
    private QuestLedger ledger;
    private QuestMenu menu;
    private boolean foremanEnabled;
    private Runnable unregisterPapi;
    private final ActivityTracker activity=new ActivityTracker();
    private final Set<UUID> blocked=new HashSet<>();
    private final Map<UUID,Long> lastFish=new HashMap<>(),lastMob=new HashMap<>(),nextSample=new HashMap<>();
    private static final Set<Material> FISH=Set.of(Material.COD,Material.SALMON,Material.PUFFERFISH,Material.TROPICAL_FISH);

    @Override public void onEnable(){
        try{
            saveDefaultConfig();
            var names=getConfig().getStringList("survival-worlds");
            if(names.isEmpty()||names.stream().anyMatch(n->n.isBlank()||!n.equals(n.strip())))throw new IllegalArgumentException("survival-worlds must contain exact non-blank world names");
            worlds=Set.copyOf(names);
            ledger=new QuestLedger(new QuestStore(getDataFolder().toPath().resolve("players")),rules("daily"),rules("weekly"));
        }catch(RuntimeException ex){
            getLogger().log(Level.SEVERE,"Invalid quest configuration. No progress will be changed.",ex);
            getServer().getPluginManager().disablePlugin(this);return;
        }
        if(worlds.stream().anyMatch(n->n.equalsIgnoreCase("hub")||n.equalsIgnoreCase("lobby")))
            getLogger().warning("Configured survival worlds include a hub/lobby name. Check the world allowlist before launch.");
        foremanEnabled=getConfig().getBoolean("integrations.foreman",true);
        var reports=Objects.requireNonNull(getCommand("questdonation"));
        reports.setExecutor(this::donationReport);reports.setTabCompleter((sender,command,label,args)->List.of());
        menu=new QuestMenu(this);
        var cmd=Objects.requireNonNull(getCommand("quests"));
        cmd.setExecutor(this);cmd.setTabCompleter(this);
        getServer().getPluginManager().registerEvents(this,this);
        if(getConfig().getBoolean("integrations.placeholderapi",true)&&enabled("PlaceholderAPI")){
            try{unregisterPapi=QuestPlaceholders.install(ledger);}catch(RuntimeException|LinkageError ex){getLogger().log(Level.WARNING,"PlaceholderAPI integration unavailable.",ex);}
        }
        for(Player player:Bukkit.getOnlinePlayers())if(player.hasPermission(USE))ensure(player);
        Bukkit.getScheduler().runTaskTimer(this,this::sample,20L,20L);
        getLogger().info("EloadoaQuests 0.2.0 enabled; Foreman donations "+(foremanEnabled?"accepted":"disabled")+". Rewards are cosmetic only.");
    }
    private Rules rules(String key){
        ConfigurationSection section=getConfig().getConfigurationSection(key);
        if(section==null)throw new IllegalArgumentException("Missing "+key);
        EnumMap<Objective,Integer> targets=new EnumMap<>(Objective.class);
        for(Objective o:Objective.values())targets.put(o,exactInt(section,o.key));
        return new Rules(targets,exactInt(section,"reward-points"));
    }
    private static int exactInt(ConfigurationSection section,String key){
        Object value=section.get(key);
        if(!(value instanceof Integer i))throw new IllegalArgumentException(section.getName()+"."+key+" must be an integer");
        return i;
    }
    boolean enabled(String name){return getServer().getPluginManager().isPluginEnabled(name);}
    boolean foremanAvailable(){return foremanEnabled&&enabled("Skript");}
    boolean eligible(Player p){
        return QuestPolicy.eligible(p.isOnline(),p.isDead(),p.isFlying(),p.getGameMode()==GameMode.SURVIVAL,worlds.contains(p.getWorld().getName()),p.hasPermission(USE),p.hasPermission(EARN));
    }
    private static long clock(){return System.nanoTime()/1000000L;}
    private void fail(Player p,Throwable ex){
        UUID id=p.getUniqueId();
        if(blocked.add(id)){
            getLogger().log(Level.WARNING,"Quest progress paused for "+id+". Inspect the data file and storage before restarting or reconnecting.",ex);
            p.sendMessage(Component.text("Quest progress is unavailable. Staff have been notified in the server log.",NamedTextColor.RED));
        }
        ledger.evict(id);reset(id);if(menu!=null)menu.refresh(p,null);
    }
    QuestState ensure(Player p){
        if(blocked.contains(p.getUniqueId()))return null;
        try{return ledger.ensure(p.getUniqueId(),today());}
        catch(IOException|RuntimeException ex){fail(p,ex);return null;}
    }
    private void credit(Player p,Map<Objective,Long> counts,String biome,LocalDate day){
        if(!eligible(p)||blocked.contains(p.getUniqueId()))return;
        QuestState prior=ledger.cached(p.getUniqueId());
        QuestState.Update update;
        try{update=ledger.credit(p.getUniqueId(),day,counts,biome);}
        catch(IOException|RuntimeException ex){fail(p,ex);return;}
        publish(p,prior,update);
    }
    private void publish(Player p,QuestState prior,QuestState.Update update){
        // Only publish after successful durable commit. UI trouble must not roll back or pause a committed reward.
        try{
            for(Completion completion:update.completions()){
                p.sendMessage(Component.text("QUEST COMPLETE: ",NamedTextColor.GOLD)
                        .append(Component.text((completion.weekly()?"Weekly ":"Daily ")+completion.objective().label,NamedTextColor.GREEN))
                        .append(Component.text("  +"+completion.points()+" quest points",NamedTextColor.YELLOW)));
            }
            if(!update.completions().isEmpty()){
                p.playSound(p.getLocation(),Sound.UI_TOAST_CHALLENGE_COMPLETE,0.65f,1.1f);
                if(prior!=null&&prior.badge()!=update.state().badge())
                    p.showTitle(Title.title(Component.text("Quest milestone",NamedTextColor.GOLD),Component.text(update.state().badge().label,NamedTextColor.AQUA),Title.Times.times(Duration.ofMillis(500),Duration.ofMillis(2500),Duration.ofMillis(750))));
            }
            if(menu!=null&&prior!=update.state())menu.refresh(p,update.state());
        }catch(RuntimeException ex){getLogger().log(Level.WARNING,"Quest saved; notification/menu refresh failed.",ex);}
    }
    private void sample(){
        long now=clock();LocalDate day=today();
        for(Player p:Bukkit.getOnlinePlayers()){
            UUID id=p.getUniqueId();
            if(!p.hasPermission(USE)){reset(id);ledger.evict(id);if(menu.isOpen(p))p.closeInventory();continue;}
            if(blocked.contains(id))continue;
            QuestState cached=ledger.cached(id);
            boolean periodChanged=cached==null||!cached.daily.start().equals(day);
            if(periodChanged){
                cached=ensure(p);
                if(cached==null)continue;
            }
            if(!eligible(p)){
                activity.reset(id);nextSample.remove(id);
                if(periodChanged&&menu.isOpen(p))menu.refresh(p,cached);
                continue;
            }
            // Stagger independent one-minute samplers over a minute. No batch of 100 forced writes on one tick.
            long due=nextSample.computeIfAbsent(id,key->now+Math.floorMod(key.hashCode(),60)*1000L);
            if(now<due){if(periodChanged&&menu.isOpen(p))menu.refresh(p,cached);continue;}
            nextSample.put(id,now+60000L);
            if(activity.sample(id,p.getWorld().getUID(),day,now)){
                String biome=p.getLocation().getBlock().getBiome().getKey().toString();
                credit(p,Map.of(Objective.ACTIVE,1L),biome,day);
            }else if(menu.isOpen(p))menu.refresh(p,cached);
        }
    }
    private void mark(Player p){if(eligible(p)&&!blocked.contains(p.getUniqueId()))activity.mark(p.getUniqueId(),clock());}
    private static boolean throttle(Map<UUID,Long> times,UUID id,long now,long ms){
        Long prior=times.get(id);if(!QuestPolicy.cooldown(prior,now,ms))return false;
        times.put(id,now);return true;
    }
    @EventHandler(priority=EventPriority.MONITOR,ignoreCancelled=true)
    public void move(PlayerMoveEvent e){
        if(e instanceof PlayerTeleportEvent||e.getTo()==null||!Objects.equals(e.getFrom().getWorld(),e.getTo().getWorld()))return;
        if(e.getFrom().getBlockX()!=e.getTo().getBlockX()||e.getFrom().getBlockY()!=e.getTo().getBlockY()||e.getFrom().getBlockZ()!=e.getTo().getBlockZ())mark(e.getPlayer());
    }
    @EventHandler(priority=EventPriority.MONITOR,ignoreCancelled=true) public void breakBlock(BlockBreakEvent e){mark(e.getPlayer());}
    @EventHandler(priority=EventPriority.MONITOR,ignoreCancelled=true) public void placeBlock(BlockPlaceEvent e){mark(e.getPlayer());}
    @EventHandler(priority=EventPriority.MONITOR,ignoreCancelled=true)
    public void interact(PlayerInteractEvent e){if(e.getClickedBlock()!=null&&e.getHand()==EquipmentSlot.HAND)mark(e.getPlayer());}
    @EventHandler(priority=EventPriority.MONITOR,ignoreCancelled=true)
    public void fish(PlayerFishEvent e){
        Player p=e.getPlayer();
        if(e.getState()!=PlayerFishEvent.State.CAUGHT_FISH||!(e.getCaught() instanceof Item item)||!FISH.contains(item.getItemStack().getType())||!eligible(p))return;
        if(throttle(lastFish,p.getUniqueId(),clock(),5000)){mark(p);credit(p,Map.of(Objective.FISH,1L),null,today());}
    }
    @EventHandler(priority=EventPriority.MONITOR,ignoreCancelled=true)
    public void death(EntityDeathEvent e){
        if(e.getEntity() instanceof Player p){reset(p.getUniqueId());return;}
        Player killer=e.getEntity().getKiller();
        if(killer==null||!(e.getEntity() instanceof Enemy)||e.getEntity().getEntitySpawnReason()!=CreatureSpawnEvent.SpawnReason.NATURAL
                ||!e.getEntity().getWorld().equals(killer.getWorld())||!eligible(killer))return;
        if(throttle(lastMob,killer.getUniqueId(),clock(),2000)){mark(killer);credit(killer,Map.of(Objective.HOSTILE,1L),null,today());}
    }
    /**
     * The Foreman script reports each donation here after taking the items and updating its own totals.
     * Only the server console itself may report: permissions, operator status, RCON and command blocks do not count.
     * Nothing may be thrown back into the script.
     */
    private boolean donationReport(CommandSender sender,Command command,String label,String[] args){
        if(sender!=Bukkit.getConsoleSender()){
            sender.sendMessage("Only the Foreman script can report donations.");
            getLogger().warning("Refused a donation report from "+sender.getName()+".");return true;
        }
        if(!foremanEnabled)return true;
        DonationReport report;
        try{report=DonationReport.parse(args);}
        catch(IllegalArgumentException ex){getLogger().warning("Ignored an invalid donation report: "+ex.getMessage());return true;}
        Player p=Bukkit.getPlayer(report.player());
        if(p==null||!eligible(p)||blocked.contains(report.player()))return true;
        try{
            QuestState prior=ledger.cached(report.player());
            var update=ledger.donate(report.player(),today(),report.amount(),report.id());
            if(update.isPresent())publish(p,prior,update.get());
            else getLogger().warning("Ignored a repeated donation report "+report.id()+".");
        }catch(IOException|RuntimeException|LinkageError ex){
            getLogger().severe("Donation "+report.id()+" of "+report.amount()+" got no quest progress. It will not be retried.");
            fail(p,ex);
        }
        return true;
    }
    private void reset(UUID id){activity.reset(id);nextSample.remove(id);}
    @EventHandler(priority=EventPriority.MONITOR,ignoreCancelled=true) public void teleport(PlayerTeleportEvent e){reset(e.getPlayer().getUniqueId());}
    @EventHandler public void worldChange(PlayerChangedWorldEvent e){reset(e.getPlayer().getUniqueId());}
    @EventHandler(priority=EventPriority.MONITOR,ignoreCancelled=true) public void modeChange(PlayerGameModeChangeEvent e){reset(e.getPlayer().getUniqueId());}
    @EventHandler(priority=EventPriority.MONITOR,ignoreCancelled=true) public void flight(PlayerToggleFlightEvent e){reset(e.getPlayer().getUniqueId());}
    @EventHandler public void respawn(PlayerRespawnEvent e){reset(e.getPlayer().getUniqueId());}
    @EventHandler public void join(PlayerJoinEvent e){if(e.getPlayer().hasPermission(USE))ensure(e.getPlayer());}
    @EventHandler public void quit(PlayerQuitEvent e){
        UUID id=e.getPlayer().getUniqueId();reset(id);blocked.remove(id);lastFish.remove(id);lastMob.remove(id);ledger.evict(id);
    }
    @EventHandler public void click(InventoryClickEvent e){menu.click(e);}
    @EventHandler public void drag(InventoryDragEvent e){if(e.getView().getTopInventory().getHolder() instanceof QuestMenu.Holder)e.setCancelled(true);}

    @Override public boolean onCommand(CommandSender sender,Command command,String label,String[] args){
        if(!(sender instanceof Player p)){sender.sendMessage("Quest menus are player-only.");return true;}
        if(!p.hasPermission(USE)){p.sendMessage(Component.text("You do not have permission to use quests.",NamedTextColor.RED));return true;}
        if(args.length>1||(args.length==1&&!Set.of("daily","weekly","lifetime","help").contains(args[0].toLowerCase(Locale.ROOT))))return false;
        String arg=args.length==0?"daily":args[0].toLowerCase(Locale.ROOT);
        if("help".equals(arg)){
            p.sendMessage(Component.text("/quests [daily|weekly|lifetime] | Earn cosmetic points by eligible survival activity. No cash, items or XP rewards.",NamedTextColor.GOLD));return true;
        }
        menu.open(p,QuestMenu.Page.valueOf(arg.toUpperCase(Locale.ROOT)));return true;
    }
    @Override public List<String> onTabComplete(CommandSender sender,Command cmd,String alias,String[] args){
        if(args.length!=1||!sender.hasPermission(USE))return List.of();
        return List.of("daily","weekly","lifetime","help").stream().filter(a->a.startsWith(args[0].toLowerCase(Locale.ROOT))).toList();
    }
    @Override public void onDisable(){
        if(menu!=null){for(Player p:Bukkit.getOnlinePlayers())if(menu.isOpen(p))p.closeInventory();}
        if(unregisterPapi!=null)try{unregisterPapi.run();}catch(RuntimeException|LinkageError ignored){}
        activity.clear();blocked.clear();lastFish.clear();lastMob.clear();nextSample.clear();if(ledger!=null)ledger.clear();
    }
}
