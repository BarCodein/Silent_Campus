import java.time.Instant;
import java.util.*;

/** Synthetic evidence only. Distinct class-local work must stay distinct from shared work. */
public class MoocIdentityTest {
    record Key(String account, String course, String term, String owner, String item, String phase) {}
    record Sample(Key key, String title, Instant due) {}
    enum Match { DISTINCT, POSSIBLE, AGREES, CONFLICT }

    static Match compare(Sample left, Sample right) {
        var a=left.key();
        var b=right.key();
        if (!a.account().equals(b.account()) || !a.course().equals(b.course()) ||
                !a.term().equals(b.term()) || !a.owner().equals(b.owner()) ||
                !a.phase().equals(b.phase())) return Match.DISTINCT;
        if (a.item().isBlank() || b.item().isBlank())
            return left.title().equals(right.title()) && left.due().equals(right.due())
                    ? Match.POSSIBLE : Match.DISTINCT;
        if (!a.item().equals(b.item())) return Match.DISTINCT;
        return left.due().equals(right.due()) ? Match.AGREES : Match.CONFLICT;
    }

    static void verify(Match expected, Sample a, Sample b) {
        if (compare(a,b) != expected || compare(b,a) != expected)
            throw new AssertionError("bad identity decision");
    }
    public static void main(String[] args) {
        var due=Instant.parse("2027-01-01T13:00:00Z");
        var original=new Key("A","C","S","source","1","submission");
        var base=new Sample(original,"task",due);
        verify(Match.AGREES,base,new Sample(original,"renamed",due));
        verify(Match.CONFLICT,base,new Sample(original,"task",due.plusSeconds(3600)));
        verify(Match.POSSIBLE,base,new Sample(new Key("A","C","S","source","","submission"),"task",due));
        var different=List.of(
                new Key("A","D","S","source","1","submission"),
                new Key("A","C","T","source","1","submission"),
                new Key("B","C","S","source","1","submission"),
                new Key("A","C","S","class1","1","submission"),
                new Key("A","C","S","source","2","submission"),
                new Key("A","C","S","source","1","review"));
        for(var key:different) verify(Match.DISTINCT,base,new Sample(key,"task",due));
        System.out.println("synthetic=9 agrees=1 conflict=1 possible=1 distinct=6");
    }
}
