import java.io.File;
import java.io.IOException;
import java.lang.reflect.Array;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.RecordComponent;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Random;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Offline, dependency-free differential harness; compile with javac --release 21.
 * Usage: java -cp verification/classes CompareCore original.jar reconstructed.jar target/compile-classpath.txt
 * The tested plugin and its dependencies are loaded separately, never from the harness class path.
 * This finite suite does not test Bukkit lifecycle, persistence, commands, GUI or server integration.
 */
public final class CompareCore {
    private static final String PKG = "com.minevegascasino.plugin.";
    private static Map<String,String> packageLayout = Map.of();
    private static Map<String,String> legacyNames = Map.of();
    private static final long[] SEEDS = {0, 1, -1, 42, 113, 20260617,
            Long.MIN_VALUE, Long.MAX_VALUE, 0x123456789abcdefL, -7046029254386353131L};
    private static final String[] CORE = {"Odds", "BlackjackTable", "PokerTable", "PlinkoPlan",
            "PlinkoTable", "WheelPlan", "WheelTable", "SpinPlan", "RoulettePlan", "RouletteTable", "RacePlan"};
    private static long cases;
    private static long assertions;
    private static long failures;
    private static long diagnostics;
    private static String section = "startup";
    private static Side left;
    private static Side right;

    @FunctionalInterface
    interface Probe { Object run(Side side) throws Throwable; }
    @FunctionalInterface
    interface Suite { void run() throws Throwable; }

    public static void main(String[] args) {
        int exit = 0;
        Locale.setDefault(Locale.ROOT);
        try {
            if (args.length == 1 && (args[0].equals("--help") || args[0].equals("-h"))) {
                usage();
                return;
            }
            if (args.length != 3) {
                usage();
                System.exit(2);
            }
            loadPackageLayout();
            Path a = requireFile(args[0]);
            Path b = requireFile(args[1]);
            Path cp = requireFile(args[2]);
            List<Path> deps = dependencies(cp);
            String shaA = sha256(a);
            String shaB = sha256(b);
            boolean self = shaA.equals(shaB);
            System.out.println("CompareCore: Java " + System.getProperty("java.version") + "; release-21 harness; locale=ROOT");
            System.out.println("ORIGINAL      " + a + " sha256=" + shaA);
            System.out.println("RECONSTRUCTED " + b + " sha256=" + shaB);
            System.out.println("Dependencies: " + deps.size() + "; isolated URLClassLoaders, parent=platform");
            System.out.println(self ? "MODE=SELF_COMPARISON: identical bytes; harness check only, NOT reconstruction validation."
                    : "MODE=DIFFERENTIAL: distinct artifact bytes.");
            try (Side l = new Side(a, deps); Side r = new Side(b, deps)) {
                left = l;
                right = r;
                group("Isolation", () -> {
                    for (String name : CORE) {
                        cases++;
                        Class<?> lc = l.type(name);
                        Class<?> rc = r.type(name);
                        require(lc != rc && lc.getClassLoader() == l.loader && rc.getClassLoader() == r.loader,
                                "separate plugin class " + name);
                        require(Path.of(lc.getProtectionDomain().getCodeSource().getLocation().toURI()).toRealPath().equals(a),
                                "original class origin " + name);
                        require(Path.of(rc.getProtectionDomain().getCodeSource().getLocation().toURI()).toRealPath().equals(b),
                                "reconstructed class origin " + name);
                        check(name + ".static constants", s -> s.constants(name));
                    }
                });
                group("Odds", CompareCore::odds);
                group("BlackjackTable", CompareCore::blackjack);
                group("PokerTable", CompareCore::poker);
                group("PlinkoTable", CompareCore::plinkoTable);
                group("PlinkoPlan", CompareCore::plinkoPlan);
                group("WheelTable", CompareCore::wheelTable);
                group("WheelPlan", CompareCore::wheelPlan);
                group("SpinPlan", CompareCore::spinPlan);
                group("RouletteTable", CompareCore::rouletteTable);
                group("RoulettePlan", CompareCore::roulettePlan);
                group("RacePlan", CompareCore::racePlan);
            }
            System.out.printf(Locale.ROOT, "TOTAL cases=%d assertions=%d failures=%d%n", cases, assertions, failures);
            System.out.println("Counts: case=scenario or method batch; assertion=compared leaf/shape or explicit guard; mismatches include exact path.");
            System.out.println("Floating-point comparison: exact IEEE-754 bits, including signed zero; NaNs canonicalized. RNG internals excluded.");
            System.out.println("LIMITS: finite seeds/inputs, no Minecraft/Bukkit startup, server lifecycle, rendering, network, or persistence coverage.");
            if (failures != 0) exit = 1;
            else System.out.println(self ? "SELF-COMPARISON PASS ONLY; reconstruction remains UNTESTED." : "DIFFERENTIAL PASS (covered cases only).");
        } catch (Throwable t) {
            System.err.println("HARNESS ERROR: " + t);
            t.printStackTrace(System.err);
            exit = 2;
        }
        System.exit(exit);
    }

    private static void group(String name, Suite suite) {
        section = name;
        long c = cases, a = assertions, f = failures;
        try { suite.run(); }
        catch (Throwable t) { fail(name + ".suite", "completed", describe(t)); }
        System.out.printf(Locale.ROOT, "%s cases=%d assertions=%d failures=%d%n", name, cases-c, assertions-a, failures-f);
    }

    private static void check(String label, Probe probe) {
        cases++;
        Object a = null, b = null;
        Throwable ea = null, eb = null;
        try { a = normalize(probe.run(left), new IdentityHashMap<>()); } catch (Throwable t) { ea = t; }
        try { b = normalize(probe.run(right), new IdentityHashMap<>()); } catch (Throwable t) { eb = t; }
        if (ea != null || eb != null) {
            assertions++;
            fail(label, ea == null ? "returned " + shortText(a) : describe(ea),
                    eb == null ? "returned " + shortText(b) : describe(eb));
            return;
        }
        compare(section + "/" + label, a, b);
    }

    private static void expected(String label, String exception, Probe probe) {
        check(label, s -> {
            try { probe.run(s); }
            catch (InvocationTargetException t) {
                Throwable cause = t.getCause();
                if (!legacyName(cause.getClass().getName()).equals(exception)) throw cause;
                return List.of(legacyName(cause.getClass().getName()), String.valueOf(cause.getMessage()));
            }
            throw new AssertionError("Expected " + exception + " but returned normally");
        });
    }

    private static void setup(String name, Object... args) throws Throwable {
        left.current = left.make(name, args);
        right.current = right.make(name, args);
        check(name + ".initial fields", s -> s.current);
    }

    private static void calls(String label, String names, Object... args) {
        check(label, s -> s.batch(s.current, names, args));
    }

    private static void statics(String label, String cls, String names, Object... args) {
        check(label, s -> s.batch(s.type(cls), names, args));
    }

    private static void odds() throws Throwable {
        int[][] weights = {{1}, {1, 2, 3}, {0, 7, 0, 2}, {17, 11, 9, 7, 5, 3, 2, 1}};
        for (int cfg = 0; cfg < weights.length; cfg++) {
            int[] w = weights[cfg];
            double[] pair = new double[w.length], triple = new double[w.length];
            for (int i=0; i<w.length; i++) { pair[i] = i * 0.25; triple[i] = 2.0 + i * 1.75; }
            setup("Odds", w, pair, triple);
            calls("config="+cfg, "size,totalWeight,rtp,hitRate,tripleRate,rtpByEnumeration,hitRateByEnumeration");
            for (int i=0; i<w.length; i++) calls("index="+i, "weight,pairPay,triplePay,probability", i);
            for (int i=0; i<w.length; i++) for (int j=0; j<w.length; j++) for (int k=0; k<w.length; k++)
                calls("triple="+i+","+j+","+k, "multiplier,isTriple", i,j,k);
            for (long seed : SEEDS) {
                check("seed="+seed, s -> {
                    Random r = new Random(seed);
                    List<Object> out = new ArrayList<>();
                    for (int i=0; i<256; i++) {
                        out.add(s.call(s.current,"pick",r));
                        out.add(s.call(s.current,"spin",r));
                    }
                    out.add(r.nextLong());
                    return out;
                });
            }
        }
        check("constructor defensive copies", s -> {
            int[] w={1,2}; double[] p={1,2}, t={3,4};
            Object o=s.make("Odds",w,p,t); w[0]=99; p[0]=99; t[0]=99;
            return s.batch(o,"weight,pairPay,triplePay,probability",0);
        });
        expected("empty", "java.lang.IllegalArgumentException", s -> s.make("Odds",new int[0],new double[0],new double[0]));
        expected("length mismatch", "java.lang.IllegalArgumentException", s -> s.make("Odds",new int[]{1},new double[0],new double[]{1}));
        expected("negative weight", "java.lang.IllegalArgumentException", s -> s.make("Odds",new int[]{-1,2},new double[]{1,2},new double[]{2,3}));
        expected("zero weight sum", "java.lang.IllegalArgumentException", s -> s.make("Odds",new int[]{0},new double[]{1},new double[]{2}));
    }

    private static void blackjack() throws Throwable {
        for (int card=-53; card<105; card++) statics("card="+card,"BlackjackTable","rank,suit,points,cardName",card);
        List<int[]> hands=new ArrayList<>(List.of(new int[0],new int[]{0},new int[]{0,12},new int[]{0,13},
                new int[]{0,6},new int[]{9,7},new int[]{9,9,9},new int[]{0,13,26,39,8},new int[]{1,2,3,4,5}));
        for (int a=0; a<13; a++) for (int b=0; b<13; b++) hands.add(new int[]{a,b+13});
        for (int i=0; i<hands.size(); i++) {
            int[] h=hands.get(i);
            for (int n=0; n<=h.length; n++) statics("hand="+i+" prefix="+n,"BlackjackTable",
                    "total,soft,blackjack,bust,dealerHits,handName,totalName",h,n);
            for (int[] d : hands.subList(0,10)) statics("result hand="+i+" dealer="+Arrays.toString(d),
                    "BlackjackTable","result",h,h.length,d,d.length);
        }
        for (int result=-1; result<=5; result++) {
            statics("result metadata="+result,"BlackjackTable","multiplier,resultName,resultTag",result);
            for (int bet : new int[]{-1,0,1,3,25,1001,Integer.MAX_VALUE})
                statics("payout="+bet+","+result,"BlackjackTable","payout",bet,result);
        }
        for (long seed : SEEDS) {
            setup("BlackjackTable$Shoe",seed);
            calls("seed="+seed,"seed,left");
            check("draw across auto reshuffle seed="+seed,s -> draws(s,640));
            for (int n : new int[]{0,1,312,313}) check("ensure="+n+" seed="+seed,s -> {
                s.call(s.current,"ensure",n);
                return List.of(s.call(s.current,"left"),draws(s,4));
            });
            check("forceNext defensive copy seed="+seed,s -> {
                int[] forced={0,12,51,13};
                s.call(s.current,"forceNext",forced); forced[0]=7;
                return List.of(draws(s,6),s.call(s.current,"left"));
            });
            check("forceNext null clears seed="+seed,s -> {
                s.call(s.current,"forceNext",new int[]{3,4});
                s.call(s.current,"forceNext",(Object)null);
                return draws(s,4);
            });
        }
    }

    private static void poker() throws Throwable {
        for (int c=-1; c<53; c++) statics("value="+c,"PokerTable","value",c);
        int[][] hands={{0,9,10,11,12},{1,2,3,4,5},{12,25,38,51,0},{12,25,38,0,13},
                {0,2,5,8,11},{0,1,15,29,43},{12,25,38,0,2},{12,25,0,13,2},
                {12,25,0,2,4},{0,2,18,33,50},{0,1,2,3,4},{0,9,10,11,12,25,38},
                {0,13,26,12,25,38,51},{-1,52,0,9,10,11,12}};
        List<Integer> scores=new ArrayList<>();
        for (int i=0; i<hands.length; i++) {
            int[] h=hands[i];
            for (int n=0; n<=h.length; n++) statics("hand="+i+" prefix="+n,"PokerTable","score",h,n);
            scores.add((Integer)left.stat("PokerTable","score",h,h.length));
        }
        for (int score : scores) {
            statics("score metadata="+score,"PokerTable","category,categoryName,qualifies,antePays",score);
            for (int dealer : scores) statics("result="+score+","+dealer,"PokerTable","result",score,dealer);
            for (int r=0; r<=6; r++) {
                statics("units="+r+","+score,"PokerTable","payoutUnits",r,score);
                for (int bet : new int[]{-1,0,1,17,Integer.MAX_VALUE})
                    statics("payout="+bet+","+r+","+score,"PokerTable","payout",bet,r,score);
            }
        }
        for (int v : new int[]{-1,0,1,2,3,4,5,6,7,8,9,10,Integer.MAX_VALUE})
            statics("category/result metadata="+v,"PokerTable","antePaysByCategory,resultName,resultTag",v);
        for (long bank : new long[]{-10,0,1,7,100,1001,Long.MAX_VALUE}) for (int players : new int[]{-1,0,1,2,7,20})
            statics("multiPayout="+bank+","+players,"PokerTable","multiPayout",bank,players);
        for (long seed : SEEDS) {
            setup("PokerTable$Shoe",seed);
            calls("seed="+seed,"seed,left");
            check("draw/scoring seed="+seed,s -> {
                List<Object> out=new ArrayList<>();
                for (int i=0;i<80;i++) {
                    int[] h=new int[7];
                    for(int j=0;j<h.length;j++) h[j]=(Integer)s.call(s.current,"draw");
                    out.add(h); out.add(s.stat("PokerTable","score",h,5)); out.add(s.stat("PokerTable","score",h,7));
                }
                return out;
            });
            for (int n : new int[]{0,1,52,53}) check("ensure="+n+" seed="+seed,s -> {
                Object before=s.call(s.current,"needsShuffle",n);
                s.call(s.current,"ensure",n);
                return List.of(before,s.call(s.current,"left"),draws(s,6));
            });
            check("explicit shuffle seed="+seed,s -> {s.call(s.current,"shuffle");return List.of(s.call(s.current,"left"),draws(s,52));});
        }
    }

    private static void plinkoTable() {
        statics("rates","PlinkoTable","rtp,hitRate,profitRate,pushRate");
        for (int p=-10;p<=18;p++) {
            statics("pocket="+p,"PlinkoTable","probability,multiplier,kindOf,multiplierText",p);
            if(p>=0 && p<=9) statics("count="+p,"PlinkoTable","count",p);
            for (int bet:new int[]{-1,0,1,3,1001,Integer.MAX_VALUE}) statics("payout="+bet+","+p,"PlinkoTable","payout",bet,p);
        }
    }

    private static void plinkoPlan() throws Throwable {
        for(int row=0;row<8;row++) {
            statics("row="+row,"PlinkoPlan","pinsInRow,rowY",row);
            for(int pin=0;pin<row+3;pin++) statics("pin="+row+","+pin,"PlinkoPlan","pinX",row,pin);
        }
        for(int p=0;p<9;p++) statics("pocket geometry="+p,"PlinkoPlan","pocketX",p);
        for(long seed:SEEDS) for(int forced=-2;forced<=9;forced++) {
            setup("PlinkoPlan",seed,forced);
            plinkoTrajectory("seed="+seed+" forced="+forced);
        }
        for(long seed:SEEDS) {
            setup("PlinkoPlan",seed);
            plinkoTrajectory("one-arg seed="+seed);
        }
    }

    private static void plinkoTrajectory(String id) {
        calls(id,"path,pocket,landTick,resultTick,endTick");
        for(int i=0;i<8;i++) calls(id+" row="+i,"right,pinStruck",i);
        for(int i=-1;i<=10;i++) calls(id+" point="+i,"px,py",i);
        for(double t:timeline(100,0,5,11,17,23,29,35,41,47,55,59,61,91)) calls(id+" t="+t,"at,segment",t);
    }

    private static void wheelTable() {
        statics("hitRate","WheelTable","hitRate");
        for(int divisor:new int[]{1,2,3,4,5,8}) {
            statics("divisor="+divisor,"WheelTable","rtp,profitRate",divisor);
            for(int seg=-17;seg<=32;seg++) {
                statics("segment="+seg,"WheelTable","quarters,weight,kindOf,kindOfSegment",seg);
                statics("multiplier="+seg+","+divisor,"WheelTable","multiplierText",seg,divisor);
                for(long bet:new long[]{-1,0,1,7,1001,Integer.MAX_VALUE,Long.MAX_VALUE})
                    statics("payout="+bet+","+seg+","+divisor,"WheelTable","payout",bet,seg,divisor);
            }
        }
        expected("division by zero","java.lang.ArithmeticException",s -> s.stat("WheelTable","payout",10L,0,0));
        for(long seed:SEEDS) check("roll seed="+seed,s -> {
            Random r=new Random(seed); List<Object> out=new ArrayList<>();
            for(int i=0;i<1000;i++) out.add(s.stat("WheelTable","roll",r));
            out.add(r.nextLong()); return out;
        });
    }

    private static void wheelPlan() throws Throwable {
        for(int i=-17;i<=32;i++) statics("rest="+i,"WheelPlan","restTurn",i);
        for(long seed:SEEDS) for(int kind=0;kind<5;kind++) for(int variant=0;variant<2;variant++) {
            int from=variant==0 ? -17:15, stop=variant==0 ? 32:7;
            setup("WheelPlan",from,stop,seed,kind);
            String id="seed="+seed+" kind="+kind+" from="+from+" stop="+stop;
            calls(id,"from,stop,seed,kind,landTick,resultTick,endTick,readyTick,celebration");
            double land=((Number)left.call(left.current,"landTick")).doubleValue();
            double result=((Number)left.call(left.current,"resultTick")).doubleValue();
            double end=((Number)left.call(left.current,"endTick")).doubleValue();
            for(double t:timeline((int)end+5,0,4,20,36,42,land,land+12,result,result+4,end))
                calls(id+" t="+t,"turn,speed,angle,landed,celebrating,flash,bulbs",t);
        }
    }

    private static void spinPlan() throws Throwable {
        int[][] results={{1,2,3},{2,2,3},{7,7,7},{-1,8,17}};
        for(long seed:SEEDS) for(int kind:new int[]{-1,0,1,2,3,4,6}) for(int[] symbols:results) {
            setup("SpinPlan",new double[]{-8.5,1.49,17.75},symbols,kind,seed);
            String id="seed="+seed+" kind="+kind+" symbols="+Arrays.toString(symbols);
            calls(id,"allLandedTick");
            check(id+" result fields",s -> s.fields(s.current,"tease,resultTick,endTick"));
            double result=((Number)left.field(left.current,"resultTick")).doubleValue();
            double end=((Number)left.field(left.current,"endTick")).doubleValue();
            TreeSet<Double> times=timeline((int)end+5,0,6,8,10,16,26,result,end);
            for(int reel=0;reel<3;reel++) {
                calls(id+" reel="+reel,"landTick,finalTurn",reel);
                double land=((Number)left.call(left.current,"landTick",reel)).doubleValue();
                times.addAll(timeline(0,land,land+4.5,land+12));
            }
            for(double t:times) {
                calls(id+" lever t="+t,"lever",t);
                calls(id+" lamp t="+t,"lamp",t,kind);
                for(int reel=0;reel<3;reel++) {
                    calls(id+" reel="+reel+" t="+t,"turn,speed,landed",reel,t);
                    calls(id+" bulb="+reel+" t="+t,"bulb",reel,t,kind);
                }
            }
        }
    }

    private static void rouletteTable() {
        for(int p=-38;p<=74;p++) {
            statics("pocket="+p,"RouletteTable","slotColor,color,slotOf",p);
            for(int color=-1;color<=3;color++) for(int bet:new int[]{-1,0,1,7,1001,Integer.MAX_VALUE})
                statics("payout="+bet+","+color+","+p,"RouletteTable","payout",bet,color,p);
        }
        for(int color=-1;color<=3;color++) statics("color="+color,"RouletteTable",
                "multiplier,probability,count,rtp,colorName,colorTag,betName,multiplierText",color);
    }

    private static void roulettePlan() throws Throwable {
        for(double angle:new double[]{-1080.5,-360,-1,-0.0,0,1,359.999,360,1080.25})
            statics("norm="+angle,"RoulettePlan","norm",angle);
        for(int pocket=0;pocket<37;pocket++) for(double from:new double[]{-720.5,0,361.25}) {
            setup("RoulettePlan",pocket,from);
            String id="pocket="+pocket+" from="+from;
            calls(id,"pocket,color,slot,resultTick,endTick,rotorFrom,rotorTo");
            for(double t:timeline(200,0,12,60,100,112,119,120,128,158,180))
                calls(id+" t="+t,"rotor,ball,track,ballHeight,ballRadius,ballXZ,landed",t);
        }
    }

    private static void racePlan() throws Throwable {
        expected("invalid negative lane","java.lang.IllegalArgumentException",s -> s.stat("RacePlan","plan",-1,0L));
        expected("invalid high lane","java.lang.IllegalArgumentException",s -> s.stat("RacePlan","plan",4,0L));
        for(long seed:SEEDS) for(int winner=0;winner<4;winner++) {
            left.current=left.stat("RacePlan","plan",winner,seed);
            right.current=right.stat("RacePlan","plan",winner,seed);
            String id="seed="+seed+" winner="+winner;
            check(id+" complete plan fields",s -> s.current);
            calls(id,"winner,seed,winnerFinishTick,lastFinishTick,resultTick,returnStartTick,returnEndTick,endTick,quacks");
            int end=(Integer)left.call(left.current,"endTick");
            TreeSet<Double> times=timeline(end+5,0,6,10,16,24,140,
                    ((Number)left.call(left.current,"resultTick")).doubleValue(),
                    ((Number)left.call(left.current,"returnStartTick")).doubleValue(),
                    ((Number)left.call(left.current,"returnEndTick")).doubleValue(),end);
            for(int lane=0;lane<4;lane++) {
                calls(id+" lane="+lane,"rank,finishTick",lane);
                times.addAll(timeline(0,((Number)left.call(left.current,"finishTick",lane)).doubleValue()));
            }
            for(double t:times) {
                calls(id+" gate t="+t,"gate",t);
                for(int lane=0;lane<4;lane++) {
                    calls(id+" lane="+lane+" t="+t,"raceProgress,progress,pace",lane,t);
                    final int ln=lane;
                    check(id+" pose lane="+lane+" t="+t,s -> {
                        Object pose=s.make("RacePlan$Pose");
                        s.call(pose,"set",-123.0,88.0,99.0);
                        s.call(s.current,"pose",ln,t,pose);
                        return pose;
                    });
                }
            }
        }
    }

    private static int[] draws(Side s, int count) throws Throwable {
        int[] result=new int[count];
        for(int i=0;i<count;i++) result[i]=(Integer)s.call(s.current,"draw");
        return result;
    }

    private static TreeSet<Double> timeline(int end, double... boundaries) {
        TreeSet<Double> result=new TreeSet<>();
        result.add(-1.0); result.add(0.0); result.add(0.5);
        for(int t=0;t<=end;t+=7) result.add(t+0.25);
        for(double t:boundaries) {
            result.add(t-0.001); result.add(t); result.add(t+0.001);
        }
        return result;
    }

    private static Object normalize(Object value, IdentityHashMap<Object,Boolean> visiting) throws Throwable {
        if(value==null || value instanceof String || value instanceof Boolean) return value;
        if(value instanceof Double d) return "double:"+Long.toHexString(Double.doubleToLongBits(d));
        if(value instanceof Float f) return "float:"+Integer.toHexString(Float.floatToIntBits(f));
        if(value instanceof Number || value instanceof Character) return value.getClass().getName()+":"+value;
        if(value instanceof Enum<?> e) return legacyName(e.getDeclaringClass().getName())+":"+e.name();
        if(value instanceof Class<?> cls) return "class:"+legacyName(cls.getName());
        if(value instanceof Random) return "<Random internals excluded>";
        if(visiting.put(value,Boolean.TRUE)!=null) return "<cycle>";
        try {
            if(value.getClass().isArray()) {
                List<Object> out=new ArrayList<>();
                for(int i=0;i<Array.getLength(value);i++) out.add(normalize(Array.get(value,i),visiting));
                return out;
            }
            if(value instanceof Collection<?> items) {
                List<Object> out=new ArrayList<>();
                for(Object item:items) out.add(normalize(item,visiting));
                return out;
            }
            if(value instanceof Map<?,?> items) {
                Map<String,Object> out=new TreeMap<>();
                for(Map.Entry<?,?> entry:items.entrySet()) out.put(String.valueOf(entry.getKey()),normalize(entry.getValue(),visiting));
                return out;
            }
            Class<?> cls=value.getClass();
            if(!cls.getName().startsWith(PKG)) throw new IllegalStateException("Unsupported result type: "+cls.getName());
            if(cls.getSimpleName().equals("Rng")) return "<plugin Rng internals excluded>";
            Map<String,Object> out=new TreeMap<>();
            out.put("$type",legacyName(cls.getName()));
            if(cls.isRecord()) {
                for(RecordComponent component:cls.getRecordComponents()) {
                    Method method=component.getAccessor(); method.setAccessible(true);
                    out.put(component.getName(),normalize(method.invoke(value),visiting));
                }
            } else {
                for(Class<?> c=cls;c!=Object.class;c=c.getSuperclass()) for(Field f:c.getDeclaredFields()) {
                    if(Modifier.isStatic(f.getModifiers()) || f.isSynthetic() || Random.class.isAssignableFrom(f.getType())
                            || f.getType().getSimpleName().equals("Rng")) continue;
                    f.setAccessible(true);
                    out.put(legacyName(c.getName())+"#"+f.getName(),normalize(f.get(value),visiting));
                }
            }
            return out;
        } finally { visiting.remove(value); }
    }

    private static void compare(String path, Object a, Object b) {
        if(a instanceof Map<?,?> am && b instanceof Map<?,?> bm) {
            assertions++;
            if(!am.keySet().equals(bm.keySet())) {fail(path+".keys",am.keySet(),bm.keySet());return;}
            for(Object key:am.keySet()) compare(path+"."+key,am.get(key),bm.get(key));
        } else if(a instanceof List<?> al && b instanceof List<?> bl) {
            assertions++;
            if(al.size()!=bl.size()) {fail(path+".length",al.size(),bl.size());return;}
            for(int i=0;i<al.size();i++) compare(path+"["+i+"]",al.get(i),bl.get(i));
        } else {
            assertions++;
            if(!Objects.equals(a,b)) fail(path,a,b);
        }
    }

    private static void require(boolean condition, String label) {
        assertions++;
        if(!condition) throw new AssertionError(label);
    }

    private static void fail(String label, Object a, Object b) {
        failures++;
        if(diagnostics++<40) System.err.println("FAIL "+section+"/"+label+"\n  original="+shortText(a)+"\n  rebuilt ="+shortText(b));
        else if(diagnostics==41) System.err.println("Further failure details suppressed; all failures still counted.");
    }

    private static String shortText(Object value) {
        String result=String.valueOf(value);
        return result.length()>400 ? result.substring(0,400)+"...":result;
    }

    private static String describe(Throwable t) {
        while(t instanceof InvocationTargetException && t.getCause()!=null) t=t.getCause();
        return legacyName(t.getClass().getName())+": "+t.getMessage();
    }

    private static void usage() {
        System.out.println("Usage: java [-Dcomparecore.packageLayout=<file>] -cp <verification/classes> CompareCore <original.jar> <reconstructed.jar> <dependency-classpath-file>");
        System.out.println("Package layout defaults to verification/package_layout.json (or beside the classes directory).");
        System.out.println("Each side tries the mapped package first, then the historical root package; missing classes still fail.");
        System.out.println("Only reflected class identities are normalized; unrelated behavior and string values are not ignored.");
    }

    private static void loadPackageLayout() throws Exception {
        String override=System.getProperty("comparecore.packageLayout");
        Path path=Path.of(override==null ? "verification/package_layout.json":override);
        if(override==null && !Files.isRegularFile(path)) {
            Path classes=Path.of(CompareCore.class.getProtectionDomain().getCodeSource().getLocation().toURI());
            Path parent=classes.toAbsolutePath().normalize().getParent();
            if(parent!=null) path=parent.resolve("package_layout.json");
        }
        String json=Files.readString(path,StandardCharsets.UTF_8);
        if(json.startsWith("\uFEFF")) json=json.substring(1);
        json=json.strip();
        if(!json.startsWith("{") || !json.endsWith("}")) throw new IOException("Invalid package layout: "+path);
        String body=json.substring(1,json.length()-1).strip();
        Pattern entry=Pattern.compile("\\s*\"([A-Za-z_][A-Za-z0-9_]*)\"\\s*:\\s*\"([A-Za-z0-9_.]*)\"\\s*");
        Map<String,String> layout=new LinkedHashMap<>(), names=new LinkedHashMap<>();
        for(String pair:body.split(",",-1)) {
            Matcher match=entry.matcher(pair);
            if(!match.matches()) throw new IOException("Invalid package-layout entry: "+pair);
            String stem=match.group(1), pkg=match.group(2);
            if(!pkg.isEmpty() && !pkg.matches("[A-Za-z_][A-Za-z0-9_]*(\\.[A-Za-z_][A-Za-z0-9_]*)*"))
                throw new IOException("Invalid relative package for "+stem+": "+pkg);
            if(stem.equals("MineVegasCasinoPlugin") && !pkg.isEmpty())
                throw new IOException("MineVegasCasinoPlugin must remain in the root plugin package");
            if(layout.putIfAbsent(stem,pkg)!=null) throw new IOException("Duplicate package-layout class: "+stem);
            if(!pkg.isEmpty()) names.put(PKG+pkg+"."+stem,PKG+stem);
        }
        packageLayout=Map.copyOf(layout);
        legacyNames=Map.copyOf(names);
        System.out.println("Package layout: "+path.toAbsolutePath().normalize()+"; mapped classes="+layout.size());
    }

    private static String legacyName(String name) {
        if(name.startsWith("[")) {
            int component=name.indexOf('L');
            return component<0 ? name:name.substring(0,component+1)+legacyName(name.substring(component+1,name.length()-1))+";";
        }
        int nested=name.indexOf('$');
        String outer=nested<0 ? name:name.substring(0,nested);
        return legacyNames.getOrDefault(outer,outer)+(nested<0 ? "":name.substring(nested));
    }

    private static Path requireFile(String value) throws IOException {
        Path path=Path.of(value).toRealPath();
        if(!Files.isRegularFile(path)) throw new IOException("Not a regular file: "+path);
        return path;
    }

    private static List<Path> dependencies(Path cp) throws IOException {
        String text=Files.readString(cp,StandardCharsets.UTF_8).strip();
        if(text.startsWith("\uFEFF")) text=text.substring(1);
        List<Path> result=new ArrayList<>();
        for(String line:text.split("\\R")) {
            if(line.isBlank()) continue;
            String delimiter=line.contains(";") ? ";":File.pathSeparator;
            // A lone Windows drive-qualified JAR has a colon that is not a classpath separator.
            String[] entries=(line.matches("^[A-Za-z]:[\\\\/].*") && !line.contains(";"))
                    ? new String[]{line}:line.split(Pattern.quote(delimiter));
            for(String entry:entries) if(!entry.isBlank()) {
                Path path=Path.of(entry.strip());
                if(!path.isAbsolute()) path=cp.getParent().resolve(path);
                path=path.toRealPath();
                if(!Files.isRegularFile(path) && !Files.isDirectory(path)) throw new IOException("Missing dependency: "+path);
                if(!result.contains(path)) result.add(path);
            }
        }
        return result;
    }

    private static String sha256(Path path) throws Exception {
        MessageDigest digest=MessageDigest.getInstance("SHA-256");
        try(var input=Files.newInputStream(path)) {
            byte[] buffer=new byte[65536]; int count;
            while((count=input.read(buffer))!=-1) digest.update(buffer,0,count);
        }
        return HexFormat.of().formatHex(digest.digest());
    }

    private static final class Side implements AutoCloseable {
        final URLClassLoader loader;
        final Map<String,Class<?>> types=new LinkedHashMap<>();
        final Map<String,Method> methods=new LinkedHashMap<>();
        Object current;

        Side(Path jar, List<Path> deps) throws Exception {
            URL[] urls=new URL[deps.size()+1]; urls[0]=jar.toUri().toURL();
            for(int i=0;i<deps.size();i++) urls[i+1]=deps.get(i).toUri().toURL();
            loader=new URLClassLoader(urls,ClassLoader.getPlatformClassLoader());
        }

        Class<?> type(String name) throws ClassNotFoundException {
            Class<?> result=types.get(name);
            if(result==null) {
                int nested=name.indexOf('$');
                String stem=nested<0 ? name:name.substring(0,nested);
                String pkg=packageLayout.get(stem);
                String mapped=pkg==null || pkg.isEmpty() ? PKG+name:PKG+pkg+"."+name;
                try { result=Class.forName(mapped,true,loader); }
                catch(ClassNotFoundException relocatedMissing) {
                    if(mapped.equals(PKG+name)) throw relocatedMissing;
                    try { result=Class.forName(PKG+name,true,loader); }
                    catch(ClassNotFoundException legacyMissing) {
                        legacyMissing.addSuppressed(relocatedMissing);
                        throw legacyMissing;
                    }
                }
                types.put(name,result);
            }
            return result;
        }

        Object make(String name, Object... args) throws Throwable {
            List<Constructor<?>> matches=new ArrayList<>();
            for(Constructor<?> c:type(name).getDeclaredConstructors()) if(matches(c.getParameterTypes(),args)) matches.add(c);
            if(matches.size()!=1) throw new NoSuchMethodException(name+" constructor matches="+matches.size()+" args="+signature(args));
            Constructor<?> c=matches.get(0); c.setAccessible(true); return c.newInstance(args);
        }

        Object stat(String cls, String method, Object... args) throws Throwable { return call(type(cls),method,args); }

        Object call(Object target, String name, Object... args) throws Throwable {
            Class<?> cls=target instanceof Class<?> c ? c:target.getClass();
            String key=cls.getName()+"#"+name+signature(args);
            Method method=methods.get(key);
            if(method==null) {
                List<Method> candidates=new ArrayList<>();
                for(Class<?> c=cls;c!=null;c=c.getSuperclass()) for(Method m:c.getDeclaredMethods())
                    if(m.getName().equals(name) && matches(m.getParameterTypes(),args)) candidates.add(m);
                if(candidates.size()!=1) throw new NoSuchMethodException(key+" matches="+candidates.size());
                method=candidates.get(0); method.setAccessible(true); methods.put(key,method);
            }
            return method.invoke(target instanceof Class<?> ? null:target,args);
        }

        Object batch(Object target, String names, Object... args) throws Throwable {
            Map<String,Object> out=new LinkedHashMap<>();
            for(String name:names.split(",")) out.put(name,call(target,name,args));
            return out;
        }

        Object field(Object target, String name) throws Exception {
            Field field=target.getClass().getDeclaredField(name); field.setAccessible(true); return field.get(target);
        }

        Object fields(Object target, String names) throws Exception {
            Map<String,Object> out=new TreeMap<>();
            for(String name:names.split(",")) out.put(name,field(target,name));
            return out;
        }

        Object constants(String name) throws Exception {
            Map<String,Object> out=new TreeMap<>();
            Field[] fields=type(name).getDeclaredFields();
            Arrays.sort(fields,Comparator.comparing(Field::getName));
            for(Field f:fields) if(Modifier.isStatic(f.getModifiers()) && !f.isSynthetic()) {
                f.setAccessible(true); out.put(f.getName(),f.get(null));
            }
            return out;
        }

        public void close() throws IOException { loader.close(); }
    }

    private static String signature(Object[] args) {
        StringBuilder out=new StringBuilder("(");
        for(Object arg:args) out.append(arg==null ? "null":legacyName(arg.getClass().getName())).append(';');
        return out.append(')').toString();
    }

    private static boolean matches(Class<?>[] types, Object[] args) {
        if(types.length!=args.length) return false;
        for(int i=0;i<types.length;i++) {
            if(args[i]==null) {if(types[i].isPrimitive()) return false; continue;}
            Class<?> expected=types[i];
            if(expected.isPrimitive()) expected=switch(expected.getName()) {
                case "int" -> Integer.class; case "long" -> Long.class; case "double" -> Double.class;
                case "float" -> Float.class; case "boolean" -> Boolean.class; case "byte" -> Byte.class;
                case "short" -> Short.class; case "char" -> Character.class;
                default -> throw new IllegalArgumentException(expected.getName());
            };
            if(!expected.isInstance(args[i])) return false;
        }
        return true;
    }
}
