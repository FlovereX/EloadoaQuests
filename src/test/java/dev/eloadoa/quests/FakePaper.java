package dev.eloadoa.quests;

import io.papermc.paper.plugin.configuration.PluginMeta;
import io.papermc.paper.plugin.provider.classloader.*;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.*;
import org.bukkit.command.*;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.plugin.*;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.*;
import java.io.*;
import java.lang.reflect.*;
import java.net.*;
import java.nio.file.*;
import java.util.*;
import java.util.logging.*;

/**
 * Runs the real plugin class through the real JavaPlugin lifecycle against a tiny fake server.
 * Plugin classes come from their own loader, so a published JAR can be tested the same way as this build.
 */
public final class FakePaper {
    /** Minimal shape of the EssentialsX calls used by the plugin. Must be public for reflection. */
    public interface EssentialsApi { Object getUser(UUID id); }
    public static final class EssentialsUser {
        private final FakePaper paper;private final UUID id;
        EssentialsUser(FakePaper paper,UUID id){this.paper=paper;this.id=id;}
        public boolean isMuted(){
            paper.essentialsThreads.add(Thread.currentThread());
            if(paper.essentialsBroken)throw new IllegalStateException("simulated EssentialsX failure");
            return paper.muted.contains(id);
        }
    }
    static final class Loader extends URLClassLoader implements ConfiguredPluginClassLoader {
        private final FakePaper paper;private final PluginDescriptionFile description;private JavaPlugin plugin;
        Loader(FakePaper paper,URL source)throws Exception{
            super(new URL[]{source},FakePaper.class.getClassLoader());this.paper=paper;
            try(InputStream in=findResource("plugin.yml").openStream()){description=new PluginDescriptionFile(in);}
        }
        @Override protected Class<?> loadClass(String name,boolean resolve)throws ClassNotFoundException{
            synchronized(getClassLoadingLock(name)){
                Class<?> found=findLoadedClass(name);
                if(found==null&&name.startsWith("dev.eloadoa."))try{found=findClass(name);}catch(ClassNotFoundException ignored){}
                return found!=null?found:super.loadClass(name,resolve);
            }
        }
        @Override public Class<?> loadClass(String name,boolean resolve,boolean global,boolean libraries)throws ClassNotFoundException{return loadClass(name,resolve);}
        @Override public URL getResource(String name){URL own=findResource(name);return own!=null?own:super.getResource(name);}
        @Override public PluginMeta getConfiguration(){return description;}
        @Override public void init(JavaPlugin p){plugin=p;p.init(paper.server,description,paper.folder.toFile(),new File("test.jar"),this,description,paper.logger);}
        @Override public JavaPlugin getPlugin(){return plugin;}
        @Override public PluginClassLoaderGroup getGroup(){return null;}
    }
    private record Handler(Plugin owner,Listener listener,Method method,EventHandler spec){}
    private static final class Task {long due,period;Runnable run;boolean dead;Plugin owner;}

    final Path folder;
    final Server server;
    final List<String> log=Collections.synchronizedList(new ArrayList<>()),broadcasts=new ArrayList<>();
    final Map<UUID,Player> online=new LinkedHashMap<>();
    final Map<String,Plugin> plugins=new HashMap<>();
    final Set<UUID> muted=new HashSet<>();
    final List<Thread> essentialsThreads=Collections.synchronizedList(new ArrayList<>());
    final Thread main=Thread.currentThread();
    boolean essentialsBroken,shutdown;
    /** Return true to simulate a failure when the plugin registers this listener. */
    java.util.function.Predicate<Listener> failListener=l->false;
    Throwable enableFailure;
    JavaPlugin plugin;
    final Map<String,PluginCommand> commands=new HashMap<>();
    private final Logger logger=Logger.getAnonymousLogger();
    private final List<Handler> handlers=new ArrayList<>();
    private final List<Task> tasks=new ArrayList<>();
    private long tick;

    FakePaper(Path folder)throws Exception{
        this.folder=folder;
        logger.setUseParentHandlers(false);
        logger.addHandler(new java.util.logging.Handler(){
            @Override public void publish(LogRecord r){log.add(r.getLevel()+" "+r.getMessage());}
            @Override public void flush(){}
            @Override public void close(){}
        });
        PluginManager manager=stub(PluginManager.class,Map.of(
            "getPlugin",a->plugins.get((String)a[0]),
            "isPluginEnabled",a->{Plugin p=a[0] instanceof Plugin q?q:plugins.get(a[0]);return p!=null&&p.isEnabled();},
            "registerEvents",a->{if(failListener.test((Listener)a[0]))throw new IllegalStateException("simulated registration failure");register((Listener)a[0],(Plugin)a[1]);return null;},
            "disablePlugin",a->{disable();return null;}));
        BukkitScheduler scheduler=stub(BukkitScheduler.class,Map.of(
            "runTask",a->schedule((Plugin)a[0],(Runnable)a[1],0,-1),
            "runTaskLater",a->schedule((Plugin)a[0],(Runnable)a[1],(Long)a[2],-1),
            "runTaskTimer",a->schedule((Plugin)a[0],(Runnable)a[1],(Long)a[2],(Long)a[3])));
        var messenger=stub(org.bukkit.plugin.messaging.Messenger.class,Map.of());
        var services=stub(ServicesManager.class,Map.of());
        Map<String,Call> calls=new HashMap<>();
        var unsafe=stub(UnsafeValues.class,Map.of());
        calls.put("getUnsafe",a->unsafe);calls.put("getLogger",a->logger);calls.put("getName",a->"FakePaper");calls.put("getVersion",a->"test");calls.put("getBukkitVersion",a->"1.21.11");
        calls.put("getPluginManager",a->manager);calls.put("getScheduler",a->scheduler);calls.put("getMessenger",a->messenger);calls.put("getServicesManager",a->services);
        calls.put("getOnlinePlayers",a->List.copyOf(online.values()));
        calls.put("getPlayer",a->a[0] instanceof UUID id?online.get(id):null);
        calls.put("isPrimaryThread",a->Thread.currentThread()==main);
        calls.put("getPluginCommand",a->commands.get((String)a[0]));
        calls.put("createBossBar",a->stub(org.bukkit.boss.BossBar.class,Map.of()));
        calls.put("broadcast",a->{broadcasts.add(plain(a[0]));return 0;});
        var console=stub(ConsoleCommandSender.class,Map.of("getName",b->"CONSOLE","isOp",b->true,"hasPermission",b->consoleMay(b[0].toString())));
        calls.put("getConsoleSender",a->console);
        calls.put("getCurrentTick",a->(int)tick);
        calls.put("shutdown",a->{shutdown=true;return null;});
        server=stub(Server.class,calls);
        Field f=Bukkit.class.getDeclaredField("server");f.setAccessible(true);f.set(null,server);
    }
    /** This build's classes, next to the running test classes. */
    static URL build()throws Exception{
        return Path.of(FakePaper.class.getProtectionDomain().getCodeSource().getLocation().toURI()).resolveSibling("classes").toUri().toURL();
    }
    /** A released JAR from dist, for checks against what servers run today. */
    static URL released(String name)throws Exception{return Path.of(build().toURI()).resolve("../../dist/"+name).normalize().toUri().toURL();}
    FakePaper enable()throws Exception{return enable(build());}
    FakePaper enable(URL source)throws Exception{
        Loader loader=new Loader(this,source);
        plugin=(JavaPlugin)loader.loadClass(loader.description.getMain()).getDeclaredConstructor().newInstance();
        for(Command c:PluginCommandYamlParser.parse(plugin)){
            commands.put(c.getName(),(PluginCommand)c);for(String alias:c.getAliases())commands.put(alias,(PluginCommand)c);
        }
        plugins.put(plugin.getName(),plugin);
        // Paper logs any enable failure and disables the plugin; the server keeps starting.
        try{plugin.setEnabled(true);}catch(Throwable t){enableFailure=t;disable();}
        return this;
    }
    void disable(){
        if(plugin!=null&&plugin.isEnabled())plugin.setEnabled(false);
        handlers.removeIf(h->h.owner()==plugin);tasks.removeIf(t->t.owner==plugin);
    }
    FakePaper essentials(){
        plugins.put("Essentials",(Plugin)java.lang.reflect.Proxy.newProxyInstance(FakePaper.class.getClassLoader(),new Class<?>[]{Plugin.class,EssentialsApi.class},
            handler(Plugin.class,Map.of("isEnabled",a->true,"getName",a->"Essentials","getUser",a->{essentialsThreads.add(Thread.currentThread());return new EssentialsUser(this,(UUID)a[0]);}))));
        return this;
    }
    FakePaper skript(){plugins.put("Skript",stub(Plugin.class,Map.of("isEnabled",a->true,"getName",a->"Skript")));return this;}
    private void register(Listener listener,Plugin owner){
        for(Method m:listener.getClass().getDeclaredMethods()){
            EventHandler spec=m.getAnnotation(EventHandler.class);
            if(spec!=null&&m.getParameterCount()==1){m.setAccessible(true);handlers.add(new Handler(owner,listener,m,spec));}
        }
    }
    <E extends Event> E fire(E event)throws Exception{
        for(Handler h:handlers.stream().sorted(Comparator.comparing(x->x.spec().priority())).toList()){
            if(!h.method().getParameterTypes()[0].isInstance(event))continue;
            if(event instanceof Cancellable c&&c.isCancelled()&&h.spec().ignoreCancelled())continue;
            h.method().invoke(h.listener(),event);
        }
        return event;
    }
    private synchronized BukkitTask schedule(Plugin owner,Runnable run,long delay,long period){
        Task t=new Task();t.owner=owner;t.run=run;t.due=tick+Math.max(1,delay);t.period=period;tasks.add(t);
        return stub(BukkitTask.class,Map.of("cancel",a->{t.dead=true;return null;}));
    }
    void tick(int count){
        for(int i=0;i<count;i++){
            tick++;List<Task> due;
            synchronized(this){tasks.removeIf(t->t.dead);due=tasks.stream().filter(t->t.due<=tick).toList();}
            for(Task t:due){if(t.dead)continue;if(t.period>0)t.due=tick+t.period;else t.dead=true;t.run.run();}
        }
    }
    /** Runs a command as Paper does, returning everything the sender was told. */
    List<String> run(Client who,String line){
        String[] parts=line.split(" ",-1);who.seen.clear();
        PluginCommand c=commands.get(parts[0]);if(c==null)throw new AssertionError("No command "+parts[0]);
        try{c.execute(who.player,parts[0],Arrays.copyOfRange(parts,1,parts.length));}
        catch(CommandException e){who.seen.add("ERROR "+e.getCause());}
        return List.copyOf(who.seen);
    }
    /** Runs a command as any sender. False when the command does not exist. */
    boolean as(CommandSender sender,String line){
        String[] parts=line.split(" ",-1);PluginCommand c=commands.get(parts[0]);
        if(c==null||!plugin.isEnabled())return false;
        c.execute(sender,parts[0],Arrays.copyOfRange(parts,1,parts.length));return true;
    }
    /** As in Bukkit, the console is an operator but does not hold permissions that default to false. */
    private boolean consoleMay(String permission){
        return plugin.getDescription().getPermissions().stream().filter(p->p.getName().equals(permission)).allMatch(p->p.getDefault().getValue(true));
    }
    boolean console(String line){return as(server.getConsoleSender(),line);}
    static final class Client {
        final UUID id=UUID.randomUUID();final String name;Player player;boolean online=true;
        final List<String> seen=new ArrayList<>();final List<byte[]> sent=new ArrayList<>();
        final Set<String> denied=new HashSet<>();
        Client(String name){this.name=name;}
        boolean saw(String text){return seen.stream().anyMatch(s->s.contains(text));}
    }
    Client join(String name){
        Client c=new Client(name);
        World world=stub(World.class,Map.of("getName",a->"world"));
        Map<String,Call> calls=new HashMap<>();
        calls.put("getUniqueId",a->c.id);calls.put("getName",a->name);calls.put("isOnline",a->c.online);
        calls.put("hasPermission",a->!c.denied.contains(a[0].toString()));calls.put("isPermissionSet",a->false);
        calls.put("getWorld",a->world);calls.put("getGameMode",a->GameMode.SURVIVAL);
        calls.put("sendMessage",a->{Object m=a[a.length-1];c.seen.add(m instanceof String s?s:plain(m));return null;});
        calls.put("sendPluginMessage",a->{c.sent.add((byte[])a[2]);return null;});
        var view=stub(org.bukkit.inventory.InventoryView.class,Map.of("getTopInventory",a->stub(org.bukkit.inventory.Inventory.class,Map.of())));
        calls.put("getOpenInventory",a->view);
        c.player=stub(Player.class,calls);online.put(c.id,c.player);return c;
    }
    void quit(Client c){c.online=false;online.remove(c.id);}
    static String plain(Object message){return message instanceof Component c?PlainTextComponentSerializer.plainText().serialize(c):String.valueOf(message);}

    interface Call {Object apply(Object[] args)throws Throwable;}
    static <T> T stub(Class<T> type,Map<String,Call> calls){
        return type.cast(java.lang.reflect.Proxy.newProxyInstance(FakePaper.class.getClassLoader(),new Class<?>[]{type},handler(type,calls)));
    }
    private static InvocationHandler handler(Class<?> type,Map<String,Call> calls){
        return (self,method,args)->{
            Call call=calls.get(method.getName());
            if(call!=null)return call.apply(args==null?new Object[0]:args);
            switch(method.getName()){
                case "equals":return self==args[0];
                case "hashCode":return System.identityHashCode(self);
                case "toString":return "fake "+type.getSimpleName();
                default:
            }
            if(method.isDefault()&&method.getDeclaringClass().getName().startsWith("net.kyori."))return InvocationHandler.invokeDefault(self,method,args);
            Class<?> r=method.getReturnType();
            if(r==boolean.class)return false;if(r==int.class)return 0;if(r==long.class)return 0L;if(r==double.class)return 0d;if(r==float.class)return 0f;
            if(r==byte.class)return (byte)0;if(r==short.class)return (short)0;if(r==char.class)return (char)0;
            if(r==String.class)return "";if(r==Optional.class)return Optional.empty();
            if(r==List.class||r==Collection.class)return List.of();if(r==Set.class)return Set.of();if(r==Map.class)return Map.of();
            return null;
        };
    }
    /** Paper finds registries through a service. Empty ones are enough to load API enums and constants. */
    public static final class Registries implements io.papermc.paper.registry.RegistryAccess {
        @SuppressWarnings({"unchecked","deprecation"})
        @Override public <T extends Keyed> Registry<T> getRegistry(Class<T> type){return stub(Registry.class,Map.of());}
        @SuppressWarnings("unchecked")
        @Override public <T extends Keyed> Registry<T> getRegistry(io.papermc.paper.registry.RegistryKey<T> key){return stub(Registry.class,Map.of());}
    }
    /** JavaPlugin asks for this service while loading; the plugin never uses it. */
    @SuppressWarnings({"deprecation","removal"})
    public static final class LegacyLoader implements PluginLoader {
        @Override public Plugin loadPlugin(File file){throw new UnsupportedOperationException();}
        @Override public PluginDescriptionFile getPluginDescription(File file){throw new UnsupportedOperationException();}
        @Override public java.util.regex.Pattern[] getPluginFileFilters(){return new java.util.regex.Pattern[0];}
        @Override public Map<Class<? extends Event>,Set<RegisteredListener>> createRegisteredListeners(Listener listener,Plugin plugin){return Map.of();}
        @Override public void enablePlugin(Plugin plugin){}
        @Override public void disablePlugin(Plugin plugin){}
    }
}
