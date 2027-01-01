package dev.eloadoa.quests;

import java.io.*;
import java.nio.channels.FileChannel;
import java.nio.file.*;
import java.time.LocalDate;
import java.util.*;
import static dev.eloadoa.quests.QuestState.*;

/** Atomic per-account snapshots. Failed writes do not publish a reward. */
final class QuestStore implements QuestLedger.Storage {
    private final Path folder;
    QuestStore(Path folder){this.folder=folder;}
    Path path(UUID id){return folder.resolve(id+".properties");}
    public QuestState load(UUID id) throws IOException {
        Path file=path(id);
        try {
            if(Files.size(file)>65536)throw new IOException("Quest file too large");
            Properties props=new Properties();
            try(InputStream in=Files.newInputStream(file)){props.load(new BoundedInputStream(in,65536));}
            if(!"1".equals(props.getProperty("schema")) || !id.toString().equals(props.getProperty("uuid"))) throw new IllegalArgumentException("Wrong schema or player");
            return new QuestState(readPeriod(props,"daily"),readPeriod(props,"weekly"),number(props,"points"),number(props,"dailyTotal"),number(props,"weeklyTotal"),donated(props));
        } catch(NoSuchFileException ex){return null;}
        catch(IllegalArgumentException|java.time.DateTimeException ex){throw new IOException("Invalid quest data; restore a valid backup",ex);}
    }
    /** Absent in data saved by 0.1.0, which also ignores it after a rollback. */
    private static List<UUID> donated(Properties p){
        String ids=p.getProperty("donations.recent","");
        return ids.isEmpty()?List.of():Arrays.stream(ids.split(",",-1)).map(UUID::fromString).toList();
    }
    private static Period readPeriod(Properties p,String prefix) {
        LocalDate date=LocalDate.parse(required(p,prefix+".start"));
        EnumMap<Objective,Integer> targets=new EnumMap<>(Objective.class),counts=new EnumMap<>(Objective.class);
        for(Objective o:Objective.values()){
            targets.put(o,integer(p,prefix+".target."+o.key));counts.put(o,integer(p,prefix+".progress."+o.key));
        }
        String encoded=required(p,prefix+".biomes");
        Set<String> biomes=encoded.isEmpty()?Set.of():Set.of(encoded.split(",",-1));
        return new Period(date,new Rules(targets,integer(p,prefix+".reward")),counts,biomes);
    }
    private static String required(Properties p,String key){String v=p.getProperty(key);if(v==null)throw new IllegalArgumentException("Missing "+key);return v;}
    private static int integer(Properties p,String key){return Integer.parseInt(required(p,key));}
    private static long number(Properties p,String key){return Long.parseLong(required(p,key));}
    private static void putPeriod(Properties p,String prefix,Period period){
        p.setProperty(prefix+".start",period.start().toString());
        p.setProperty(prefix+".reward",Integer.toString(period.rules().reward()));
        for(Objective o:Objective.values()){
            p.setProperty(prefix+".target."+o.key,Integer.toString(period.rules().target(o)));
            p.setProperty(prefix+".progress."+o.key,Integer.toString(period.count(o)));
        }
        p.setProperty(prefix+".biomes",String.join(",",new TreeSet<>(period.biomes())));
    }
    public void save(UUID id,QuestState state)throws IOException{
        Properties p=new Properties();p.setProperty("schema","1");p.setProperty("uuid",id.toString());
        p.setProperty("points",Long.toString(state.points));p.setProperty("dailyTotal",Long.toString(state.dailyTotal));p.setProperty("weeklyTotal",Long.toString(state.weeklyTotal));
        p.setProperty("donations.recent",String.join(",",state.donated.stream().map(UUID::toString).toList()));
        putPeriod(p,"daily",state.daily);putPeriod(p,"weekly",state.weekly);
        Files.createDirectories(folder);Path temp=Files.createTempFile(folder,id+"-", ".tmp");
        try{
            try(OutputStream out=Files.newOutputStream(temp)){p.store(out,"EloadoaQuests schema 1");}
            if(Files.size(temp)>65536)throw new IOException("Quest file too large");
            try(FileChannel channel=FileChannel.open(temp,StandardOpenOption.WRITE)){channel.force(true);}
            Files.move(temp,path(id),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
        }finally{try{Files.deleteIfExists(temp);}catch(IOException ignored){}}
    }
    // Limit the actual input even if the file grows after the initial size check.
    private static final class BoundedInputStream extends FilterInputStream {
        int remaining;
        BoundedInputStream(InputStream in,int remaining){super(in);this.remaining=remaining;}
        @Override public int read()throws IOException{int b=super.read();if(b>=0 && --remaining<0)throw new IOException("Quest file too large");return b;}
        @Override public int read(byte[] b,int off,int len)throws IOException{
            int n=super.read(b,off,Math.min(len,remaining+1));if(n>0&&(remaining-=n)<0)throw new IOException("Quest file too large");return n;
        }
    }
}
