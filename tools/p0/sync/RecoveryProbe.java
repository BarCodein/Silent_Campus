import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.TimeUnit;

/** Single-writer P0 experiment. Input consists of local integer aliases only. */
public final class RecoveryProbe {
    record Key(int source, int account, int chat, int message) {}
    record Event(Key key, int revision, boolean urgent) {}
    record Entry(int revision, boolean queued) {}
    static final class State {
        int cursor;
        final Map<Key, Entry> rows = new HashMap<>();
        int reminders() {
            return (int) rows.values().stream().filter(Entry::queued).count();
        }
        void merge(Event e) {
            Entry old = rows.get(e.key);
            if (old != null && old.revision >= e.revision) return;
            rows.put(e.key, new Entry(e.revision, e.urgent || old != null && old.queued));
        }
    }
    static State read(Path dir) throws IOException {
        var state = new State();
        Path file = dir.resolve("committed");
        if (!Files.exists(file)) return state;
        try (var in = new DataInputStream(Files.newInputStream(file))) {
            if (in.readInt() != 0x51435030) throw new IOException("format");
            state.cursor = in.readInt();
            int size = in.readInt();
            if (size < 0 || size > 100_000) throw new IOException("size");
            for (int i=0; i<size; i++) {
                Key k = new Key(in.readInt(), in.readInt(), in.readInt(), in.readInt());
                state.rows.put(k, new Entry(in.readInt(), in.readBoolean()));
            }
            if (in.read() != -1 || size != state.rows.size()) throw new IOException("invalid snapshot");
        }
        return state;
    }
    static void commit(Path dir, State s, String fault) throws IOException {
        Path temp = dir.resolve("staging");
        try (var file = new FileOutputStream(temp.toFile());
             var out = new DataOutputStream(file)) {
            out.writeInt(0x51435030);
            out.writeInt(s.cursor);
            out.writeInt(s.rows.size());
            for (var row : s.rows.entrySet()) {
                var k = row.getKey();
                out.writeInt(k.source); out.writeInt(k.account);
                out.writeInt(k.chat); out.writeInt(k.message);
                out.writeInt(row.getValue().revision);
                out.writeBoolean(row.getValue().queued);
                if (fault.equals("partial")) Runtime.getRuntime().halt(71);
            }
            out.flush();
            file.getFD().sync();
        }
        if (fault.equals("before")) Runtime.getRuntime().halt(72);
        Files.move(temp, dir.resolve("committed"), StandardCopyOption.ATOMIC_MOVE,
                StandardCopyOption.REPLACE_EXISTING);
        if (fault.equals("after")) Runtime.getRuntime().halt(73);
    }
    static int[] parse(String line) {
        if (line == null || !line.matches("[0-9]{1,6}(,[0-9]{1,6}){0,999}"))
            throw new IllegalArgumentException("expected numeric aliases");
        return Arrays.stream(line.split(",")).mapToInt(Integer::parseInt).toArray();
    }
    static Key key(int id) { return new Key(1,1,1,id); }
    static void worker(String[] args) throws IOException {
        var dir = Path.of(args[1]);
        if (!dir.toRealPath().getParent().equals(Path.of(System.getProperty("java.io.tmpdir")).toRealPath())
                || !dir.getFileName().toString().matches("quiet-sync-[0-9]+"))
            throw new IOException("expected isolated probe directory");
        var s = read(dir);
        for (int id : parse(args[4])) s.merge(new Event(key(id),1,true));
        if (args[3].equals("disconnect")) return;
        s.cursor = Math.max(s.cursor, Integer.parseInt(args[2]));
        commit(dir,s,args[3]);
    }
    static void run(Path dir, int cursor, String fault, String ids, int expected) throws Exception {
        var java = Path.of(System.getProperty("java.home"),"bin","java.exe");
        var p = new ProcessBuilder(java.toString(), "-cp", System.getProperty("java.class.path"),
                "RecoveryProbe","worker",dir.toString(),String.valueOf(cursor),fault,ids)
                .inheritIO().start();
        if (!p.waitFor(15, TimeUnit.SECONDS)) {
            p.destroyForcibly().waitFor();
            throw new IOException("worker timeout");
        }
        check(p.exitValue() == expected, fault);
    }
    static void check(boolean condition, String test) {
        if (!condition) throw new AssertionError(test);
    }
    static void shuffledReplay(Path dir) throws IOException {
        var random = new Random(20261229L);
        var events = new ArrayList<Event>();
        for (int i=1; i<=1000; i++) {
            for (int rev=1; rev<=5; rev++) {
                // Simulated importance can only rise in this fixture.
                var e = new Event(key(i),rev,i%4==0 && rev>=3);
                events.add(e);
                events.add(e);
            }
        }
        Collections.shuffle(events, random);
        State state = new State();
        for (int i=0; i<events.size(); i++) {
            state.merge(events.get(i));
            if ((i+1)%500==0) {
                state.cursor++;
                commit(dir,state,"normal");
                state=read(dir);
            }
        }
        check(state.cursor==20 && state.rows.size()==1000 && state.reminders()==250,"shuffled totals");
        for (int i=1; i<=1000; i++)
            check(new Entry(5,i%4==0).equals(state.rows.get(key(i))),"shuffled revision");
        System.out.println("shuffled=10000 reloads=20 records=1000 latestRevision=5 urgent=250 PASS");
    }
    static void verify(Path dir, int cursor, String reference) throws IOException {
        State s = read(dir);
        Set<Key> expected = new HashSet<>();
        for (int n : parse(reference)) expected.add(key(n));
        check(s.cursor == cursor && s.rows.keySet().equals(expected)
                && s.reminders() == expected.size(), "unexpected state");
    }
    static void test(Path dir, String ref, String a, String b, String retry) throws Exception {
        run(dir,1,"normal",a,0);
        verify(dir,1,a);
        run(dir,2,"disconnect",b,0);
        verify(dir,1,a);
        run(dir,2,"partial",b,71);
        verify(dir,1,a);
        run(dir,2,"before",b,72);
        verify(dir,1,a);
        run(dir,2,"after",b,73);
        verify(dir,2,ref);
        run(dir,2,"normal",retry,0);
        verify(dir,2,ref);
        run(dir,1,"normal",a,0);
        verify(dir,2,ref);
        var s = read(dir);
        System.out.printf("replay records=%d uniqueIntents=%d cursor=%d disconnect+3halts=PASS%n",
                s.rows.size(),s.reminders(),s.cursor);
        var sample = key(parse(a)[0]);
        int before = s.reminders();
        s.merge(new Event(sample,3,true));
        s.merge(new Event(sample,2,false));
        check(s.reminders()==before && s.rows.get(sample).revision==3,"late update");
        for (var k : List.of(new Key(2,1,1,sample.message),new Key(1,2,1,sample.message),
                new Key(1,1,2,sample.message))) s.merge(new Event(k,1,false));
        check(s.rows.size()==before+3 && s.reminders()==before,"namespacing");
        var quiet = new Key(2,1,1,sample.message);
        s.merge(new Event(quiet,2,true));
        s.merge(new Event(quiet,2,true));
        commit(dir,s,"normal");
        check(read(dir).reminders()==before+1,"escalation");
        System.out.println("revision+isolation+escalation=PASS");
        Files.write(dir.resolve("committed"),new byte[]{0x51});
        try { read(dir); throw new AssertionError("corrupt snapshot accepted"); }
        catch (EOFException expected) { System.out.println("truncated snapshot rejected=PASS"); }
        Files.delete(dir.resolve("committed"));
        shuffledReplay(dir);
    }
    public static void main(String[] args) throws Exception {
        if (args.length==5 && args[0].equals("worker")) { worker(args); return; }
        String[] data = {"1,2,3,4,5,6,7,8,9","5,4,3,2,1","9,8,7,6,5","5,6,7,8,9,9"};
        if (args.length==1 && args[0].equals("--stdin")) {
            var in = new BufferedReader(new InputStreamReader(System.in));
            for (int i=0;i<data.length;i++) { data[i]=in.readLine(); parse(data[i]); }
        }
        var dir=Files.createTempDirectory("quiet-sync-");
        try { test(dir,data[0],data[1],data[2],data[3]); }
        finally {
            Files.deleteIfExists(dir.resolve("staging"));
            Files.deleteIfExists(dir.resolve("committed"));
            Files.delete(dir);
        }
    }
}
