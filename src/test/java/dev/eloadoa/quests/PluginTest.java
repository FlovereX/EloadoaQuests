package dev.eloadoa.quests;

import org.bukkit.command.*;
import org.bukkit.event.player.*;
import java.io.*;
import java.nio.file.*;
import java.time.LocalDate;
import java.util.*;
import static dev.eloadoa.quests.QuestState.*;

/** Drives the real plugin through its lifecycle, events and the Foreman donation report. */
public final class PluginTest {
    private static int checks;
    private static void yes(boolean condition,String label){checks++;if(!condition)throw new AssertionError(label);}
    static void run()throws Exception{
        Path root=Files.createTempDirectory("quest-plugin-");
        donations(root);
        existingProgress(root);
        crashes(root);
        System.out.println("PASS: "+checks+" quest plugin donation, crash and compatibility checks.");
    }
    private static void config(Path folder,int daily,int weekly,boolean enabled)throws Exception{
        Files.createDirectories(folder);
        try(InputStream in=Files.newInputStream(Path.of(FakePaper.build().toURI()).resolve("config.yml"))){
            Files.writeString(folder.resolve("config.yml"),new String(in.readAllBytes(),"UTF-8")
                .replace("foreman: 32","foreman: "+daily).replace("foreman: 256","foreman: "+weekly).replace("  foreman: true","  foreman: "+enabled));
        }
    }
    /** Follows /donate in the Foreman script: the report is sent last, and only for what was taken. */
    private static final class Foreman {
        final FakePaper paper;final FakePaper.Client player;final Path folder;
        int held,remaining=100_000;String lastId;
        Foreman(Path folder,FakePaper.Client existing,boolean skript)throws Exception{
            this.folder=folder;paper=new FakePaper(folder);if(skript)paper.skript();
            player=existing==null?paper.join("Donor"):existing;player.online=true;paper.online.put(player.id,player.player);
            paper.enable();yes(paper.plugin.isEnabled(),"plugin enables: "+paper.enableFailure+" "+paper.log);
            paper.fire(new PlayerJoinEvent(player.player,(String)null));
        }
        void donate()throws Exception{
            paper.fire(new PlayerCommandPreprocessEvent(player.player,"/donate",new HashSet<>()));
            int take=Math.min(held,remaining);if(take<=0)return;
            held-=take;remaining-=take;report(take,lastId=UUID.randomUUID().toString());
        }
        void give(int amount)throws Exception{held=amount;donate();}
        boolean report(Object amount,String id){return paper.console("questdonation "+player.id+" "+amount+" "+id);}
        QuestState saved()throws Exception{return new QuestStore(folder.resolve("players")).load(player.id);}
        int daily()throws Exception{return saved().daily.count(Objective.FOREMAN);}
        int weekly()throws Exception{return saved().weekly.count(Objective.FOREMAN);}
        Foreman restart()throws Exception{paper.disable();return new Foreman(folder,player,true);}
    }
    private static void donations(Path root)throws Exception{
        Path folder=root.resolve("normal");config(folder,1000,5000,true);Foreman f=new Foreman(folder,null,true);
        f.give(64);yes(f.daily()==64&&f.weekly()==64,"accepted donation counts exactly, daily and weekly");
        f.give(0);f.donate();f.paper.tick(400);yes(f.daily()==64,"empty hand earns nothing");
        f.remaining=0;f.give(64);yes(f.daily()==64&&f.held==64,"a refused material earns nothing");
        f.remaining=10;f.give(64);yes(f.daily()==74,"a partly accepted stack counts only the accepted part");
        f.remaining=100_000;for(int i=1;i<=20;i++)f.give(i);yes(f.daily()==284,"twenty donations in one tick all count");
        f.report(20,f.lastId);f.report(64,f.lastId.toUpperCase(Locale.ROOT));yes(f.daily()==284,"repeated donation ID is refused");
        String used=f.lastId;Foreman g=f.restart();g.report(20,used);
        yes(g.daily()==284&&g.weekly()==284,"repeated donation ID is refused after a restart");
        g.give(6);yes(g.daily()==290,"new donations count after a restart");
        for(int i=0;i<80;i++)g.donate();g.paper.tick(400);yes(g.daily()==290,"empty attempts never add up");
        // Forged, malformed and ineligible reports.
        String line="questdonation "+g.player.id+" 64 ";g.paper.as(g.player.player,line+UUID.randomUUID());
        for(Class<? extends CommandSender> type:List.of(RemoteConsoleCommandSender.class,BlockCommandSender.class,ProxiedCommandSender.class,
                org.bukkit.entity.minecart.CommandMinecart.class,ConsoleCommandSender.class))
            g.paper.as(FakePaper.stub(type,Map.of("getName",a->"Forger","hasPermission",a->true,"isOp",a->true)),line+UUID.randomUUID());
        yes(g.daily()==290,"players with every permission, RCON, command blocks and console look-alikes are refused");
        yes(g.paper.plugin.getDescription().getPermissions().stream().anyMatch(p->p.getName().equals("eloadoa.quests.donation-report")&&p.getDefault()==org.bukkit.permissions.PermissionDefault.OP),"command is hidden from ordinary players");
        for(String amount:List.of("0","-1","100","4988","1.5","64.0","1e2","+5","05","NaN","<none>",""))g.report(amount,UUID.randomUUID().toString());
        for(String id:List.of("","<none>","1-1-1-1-1","not-a-uuid"))g.report(5,id);
        g.paper.console("questdonation");g.paper.console(line+UUID.randomUUID()+" extra");
        yes(g.daily()==290,"malformed reports are refused");
        yes(g.paper.log.stream().anyMatch(l->l.startsWith("WARNING")&&l.contains("donation report")),"malformed reports are logged");
        g.player.denied.add("eloadoa.quests.earn");g.give(9);g.player.denied.clear();yes(g.daily()==290,"player who may not earn gets nothing");
        g.paper.quit(g.player);g.report(7,UUID.randomUUID().toString());yes(g.daily()==290,"offline player is ignored");
        g.paper.disable();yes(!g.report(7,UUID.randomUUID().toString())&&g.daily()==290,"disabled plugin accepts nothing");
        Path off=root.resolve("off");config(off,1000,5000,false);Foreman disabled=new Foreman(off,null,true);disabled.give(8);
        yes(disabled.daily()==0,"integrations.foreman: false gives no progress");
        Path alone=root.resolve("alone");config(alone,1000,5000,true);yes(new Foreman(alone,null,false).daily()==0,"plugin runs without Skript");
        // Disk failure: neither progress nor ID, and nothing thrown into the script.
        Path disk=root.resolve("disk");config(disk,1000,5000,true);Foreman d=new Foreman(disk,null,true);d.give(5);
        Path file=new QuestStore(disk.resolve("players")).path(d.player.id),aside=disk.resolve("aside");
        Files.move(file,aside);Files.createDirectories(file.resolve("blocked"));
        String id=UUID.randomUUID().toString();yes(d.report(5,id),"failed save does not break the script");
        Files.delete(file.resolve("blocked"));Files.delete(file);Files.move(aside,file);
        yes(d.daily()==5,"failed save leaves previous progress");
        Foreman e=d.restart();e.report(5,id);yes(e.daily()==10,"an uncounted donation did not use up its ID");
        // Many donations: every one counts and the file stays within its size limit.
        Path many=root.resolve("many");config(many,1000000,1000000,true);Foreman m=new Foreman(many,null,true);
        for(int i=0;i<400;i++)m.give(2);
        yes(m.daily()==800,"many donations all count");m.report(2,m.lastId);yes(m.daily()==800,"newest IDs are always remembered");
        yes(Files.size(new QuestStore(many.resolve("players")).path(m.player.id))<20_000,"remembered IDs stay bounded");
    }
    /** Progress saved by the released plugin must survive the update, further play and a rollback. */
    private static void existingProgress(Path root)throws Exception{
        Path folder=root.resolve("released");config(folder,32,256,true);
        FakePaper old=new FakePaper(folder);var player=old.join("Veteran");old.enable(FakePaper.released("EloadoaQuests-0.1.0.jar"));
        yes(old.plugin.isEnabled(),"released plugin starts");old.disable();
        QuestStore store=new QuestStore(folder.resolve("players"));LocalDate day=today();
        QuestState seed=store.load(player.id);yes(seed!=null,"released plugin saved the player");
        Rules d=seed.daily.rules(),w=seed.weekly.rules();
        seed=seed.credit(day,d,w,Map.of(Objective.FISH,3L,Objective.HOSTILE,8L,Objective.FOREMAN,20L),"minecraft:plains").state();
        store.save(player.id,seed);
        // Remove the new key so the file is exactly what 0.1.0 writes.
        Properties p=new Properties();Path file=store.path(player.id);try(var in=Files.newInputStream(file)){p.load(in);}
        p.remove("donations.recent");try(var out=Files.newOutputStream(file)){p.store(out,null);}
        Foreman now=new Foreman(folder,player,true);QuestState before=now.saved();
        yes(before.points==5&&before.daily.count(Objective.FISH)==3&&before.daily.count(Objective.HOSTILE)==8&&before.weekly.count(Objective.FOREMAN)==20&&before.daily.biomes().contains("minecraft:plains"),"existing daily and weekly progress loads unchanged");
        player.seen.clear();now.give(64);QuestState after=now.saved();
        yes(after.daily.count(Objective.FOREMAN)==32&&after.weekly.count(Objective.FOREMAN)==84&&after.points==10&&after.dailyTotal==2,"daily quest completes once, weekly keeps counting");
        yes(player.saw("QUEST COMPLETE")&&after.daily.count(Objective.FISH)==3&&after.weekly.count(Objective.HOSTILE)==8,"other quests are untouched");
        now.give(64);yes(now.saved().points==10&&now.weekly()==148,"a completed daily quest is not paid again");
        String id=now.lastId;now.paper.disable();
        FakePaper back=new FakePaper(folder);back.online.put(player.id,player.player);back.enable(FakePaper.released("EloadoaQuests-0.1.0.jar"));
        back.fire(new PlayerJoinEvent(player.player,(String)null));
        yes(back.plugin.isEnabled()&&!player.saw("unavailable")&&back.log.stream().noneMatch(l->l.contains("paused")),"0.1.0 reads the data after a rollback");back.disable();
        yes(store.load(player.id).weekly.count(Objective.FOREMAN)==148,"progress survives the rollback");
        yes(id!=null,"donation had an ID");
    }
    /** Kills a separate process while it saves donations. Progress and IDs must always match. */
    private static void crashes(Path root)throws Exception{
        String path=Path.of(PluginTest.class.getProtectionDomain().getCodeSource().getLocation().toURI())+File.pathSeparator+Path.of(FakePaper.build().toURI());
        for(int round=0;round<6;round++){
            Path folder=root.resolve("crash-"+round),ids=root.resolve("crash-"+round+".ids");
            Process child=new ProcessBuilder(Path.of(System.getProperty("java.home"),"bin","java").toString(),"-cp",path,CrashWriter.class.getName(),folder.toString())
                .redirectError(ProcessBuilder.Redirect.DISCARD).redirectOutput(ids.toFile()).start();
            for(int i=0;i<2000&&Files.size(ids)<37L*(20+round*7);i++)Thread.sleep(5);
            Thread.sleep(round);child.destroyForcibly().waitFor();
            List<String> done=Files.readAllLines(ids).stream().filter(x->x.length()==36).toList();
            QuestLedger after=CrashWriter.ledger(folder);int total=after.ensure(CrashWriter.PLAYER,CrashWriter.DAY).daily.count(Objective.FOREMAN);
            yes(done.size()>=20&&(total==done.size()*3||total==done.size()*3+3),"killed while saving: every confirmed donation kept, at most one unconfirmed: "+total+" for "+done.size());
            for(String id:done.subList(Math.max(0,done.size()-90),done.size()))
                if(after.donate(CrashWriter.PLAYER,CrashWriter.DAY,3,UUID.fromString(id)).isPresent())throw new AssertionError("replay after a crash was counted");
            yes(after.ensure(CrashWriter.PLAYER,CrashWriter.DAY).daily.count(Objective.FOREMAN)==total,"replay after a crash changes nothing");
        }
    }
    public static final class CrashWriter {
        static final UUID PLAYER=new UUID(7,7);static final LocalDate DAY=LocalDate.of(2026,12,28);
        static QuestLedger ledger(Path folder){
            Map<Objective,Integer> targets=new EnumMap<>(Objective.class);for(Objective o:Objective.values())targets.put(o,o==Objective.FOREMAN?1_000_000:1);
            Rules rules=new Rules(targets,5);return new QuestLedger(new QuestStore(folder),rules,rules);
        }
        public static void main(String[] args)throws Exception{
            QuestLedger ledger=ledger(Path.of(args[0]));
            while(true){UUID id=UUID.randomUUID();ledger.donate(PLAYER,DAY,3,id);System.out.println(id);System.out.flush();}
        }
    }
}
