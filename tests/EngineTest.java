package kr.bbm.foldflow;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.StringReader;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class EngineTest {
    private static int passed;
    private static final long MAIN_LIMIT = 15_000_000_000L;
    private static final long SHARE_LIMIT = 100_000_000_000L;
    private static final SimPolicy.Limits LIMITS = new SimPolicy.Limits(MAIN_LIMIT, SHARE_LIMIT);
    private static final Map<Integer, Integer> SIMS = Map.of(1, 4, 2, 5);

    public static void main(String[] args) throws Exception {
        updates();
        kits();
        genericEditor();
        contextualOptions();
        shortcutCards();
        actionSearch();
        noticeMotion();
        widgetGrid();
        trashPolicy();
        independentRules();
        smartData();
        customProfiles();
        shortcutAccess();
        appOpen();
        navigation();
        homePins();
        menuMotion();
        backMotion();
        restoreOnExit();
        optionFlows();
        settingsThenOpen();
        separateDebugControls();
        localSimLines();
        editorSafety();
        executableVariables();
        nextCycle();
        thresholdsAndStickyReturn();
        ordinarySteps();
        variableTriggers();
        calendarTriggers();
        cycleWithVariables();
        fromEmpty();
        destinationBranches();
        simPreconditions();
        historyFilter();
        ambiguousHistory();
        typedConditions();
        skipInactiveReads();
        persistentOutputAndSim();
        invalidBlocks();
        monthlyLimitsFromVariables();
        System.out.println("PASS " + passed + " domain tests");
    }

    private static void updates() throws Exception {
        equal(true,UpdatePolicy.newer("0.9.9","0.10.0",false,false,false));
        equal(false,UpdatePolicy.newer("0.19.0","0.19.0",false,true,false));
        equal(false,UpdatePolicy.newer("0.19.0","0.18.0",false,true,false));
        equal(false,UpdatePolicy.newer("0.19.0","0.20.0",true,false,false));
        equal(true,UpdatePolicy.newer("0.19.0","0.20.0",true,true,false));
        equal(false,UpdatePolicy.newer("0.19.0","0.20.0",false,true,true));
        for (String bad : List.of("0.19.1/path","0.20.x","1.2","1.02.5","1.2.3-rc","0.100000.0"))
            equal(-1L,UpdatePolicy.version(bad));
        passed++;
        for (var url : List.of("https://github.com/foo","https://release-assets.githubusercontent.com/github-production-release-asset/123"))
            equal(true,UpdatePolicy.trusted(java.net.URI.create(url)));
        for (var url : List.of("http://github.com","https://github.com.bad.example","https://bad@github.com","https://github.com:9000/x","file:///private/file","https://127.0.0.1"))
            equal(false,UpdatePolicy.trusted(java.net.URI.create(url)));
        passed++;
        var hash = "a".repeat(64);
        var r = new UpdatePolicy.Release("0.20.0",false,12,"sha256:"+hash);
        equal(true,r.verified(hash,hash,12));
        equal(false,r.verified(hash,hash,11));
        equal(false,r.verified(hash,"b".repeat(64),12));
        equal(hash,UpdatePolicy.checksum(hash+"  "+r.filename()+"\n",r.filename()));
        reject(IllegalArgumentException.class,() -> UpdatePolicy.checksum(hash+"  other.apk",r.filename()));
        reject(IllegalArgumentException.class,() -> new UpdatePolicy.Release("0.20.1",false,UpdatePolicy.MAX_APK+1,"sha256:"+hash));
        equal("ff0010",UpdatePolicy.hex(new byte[]{-1,0,16}));
        passed++;
        String cert=UpdatePolicy.CERT,pkg=UpdatePolicy.PACKAGE;
        UpdatePolicy.verify("0.20.0","0.20.0",pkg,26,27,cert,cert);
        reject(IllegalArgumentException.class,() -> UpdatePolicy.verify("0.20.0","0.20.0","foreign.app",26,27,cert,cert));
        reject(IllegalArgumentException.class,() -> UpdatePolicy.verify("0.20.0","0.20.0",pkg,26,26,cert,cert));
        reject(IllegalArgumentException.class,() -> UpdatePolicy.verify("0.20.0","0.20.0",pkg,26,27,cert,hash));
        reject(IllegalArgumentException.class,() -> UpdatePolicy.verify("0.20.0","0.20.1",pkg,26,27,cert,cert));
        passed++;
    }
    private static Workflow.Result sample(Kit.Plan plan,int hit,int other,boolean reset,boolean done) throws Exception {
        return Workflow.run(plan.steps(), new Workflow.Reader() {
            public Workflow.Value read(Workflow.Source s) { throw new AssertionError(s); }
            public Workflow.Value read(Workflow.Source s,String arg) {
                if (s==Workflow.Source.NEW_MONTH || s==Workflow.Source.MARKED)
                    return Workflow.Value.parse(Workflow.Type.BOOLEAN,String.valueOf(s==Workflow.Source.NEW_MONTH ? reset : done));
                for (var role : SimRole.values()) if (s==role.source)
                    return Workflow.Value.parse(Workflow.Type.NUMBER,((arg.equals("2") ? hit : other) & role.bit())!=0
                            ? (arg.equals("2") ? "15" : "100") : "0");
                throw new AssertionError(s);
            }
        }, Map.of());
    }
    private static void kits() throws Exception {
        var caps = new java.util.EnumMap<SimRole,Kit.Limits>(SimRole.class);
        for (int mask=1;mask<=7;mask++) {
            caps.clear();
            var a = new java.util.EnumMap<SimRole,Integer>(SimRole.class);
            var b = new java.util.EnumMap<SimRole,Integer>(SimRole.class);
            for (var r : SimRole.values()) if ((mask & r.bit())!=0) {
                caps.put(r,new Kit.Limits("15","100"));
                a.put(r,2); b.put(r,1);
            }
            for (var mode : Kit.Link.values()) {
                var plan = Kit.sim(Billing.DEFAULT,caps,mode,Kit.Finish.RETURN);
                equal(mask,SimRole.mask(plan.steps()));
                equal(mask==1,plan.trigger().mode()==Trigger.Mode.SMART);
                equal(Map.of(),sample(plan,0,0,false,false).targets());
                equal(b,sample(plan,mask,0,false,false).targets());
                equal(a,sample(plan,mask,mask,false,false).targets());
                equal(a,sample(plan,0,0,true,false).targets());
                equal(Map.of(),sample(plan,mask,mask,false,true).targets());
                int first = Integer.lowestOneBit(mask);
                var one = new java.util.EnumMap<>(b);
                one.keySet().removeIf(r -> r.bit()!=first);
                equal(mode==Kit.Link.ANY ? b : mode==Kit.Link.ALL && b.size()>1 ? Map.of() : one,
                        sample(plan,first,0,false,false).targets());
                for (var stop : List.of(Kit.Finish.KEEP,Kit.Finish.REPORT)) {
                    var result = sample(Kit.sim(Billing.DEFAULT,caps,mode,stop),mask,mask,false,false);
                    equal(Map.of(),result.targets());
                    equal(stop==Kit.Finish.REPORT,!result.messages().isEmpty());
                }
                passed++;
            }
        }
        var reversed = Kit.sim(new Billing(1,31,120,SimPolicy.ZONE),Map.of(SimRole.DATA,new Kit.Limits("1","30")),Kit.Link.ANY,Kit.Finish.RETURN);
        equal(1,sample(reversed,0,0,true,false).targetSlot());
        var two = List.of("sample.first","sample.other");
        var debug = Kit.debug(two,true,true,true);
        equal(two,debug.apps());
        equal(two.get(0),AppOpenPolicy.target(debug.steps()));
        equal(true,RestorePolicy.configured(debug.steps()));
        equal(true,ShortcutOptions.access(debug.steps(),true,false).contains(ShortcutOptions.Access.NEXT));
        equal(false,ShortcutOptions.access(Kit.debug(two,false,true,false).steps(),true,false).contains(ShortcutOptions.Access.NEXT));
        reject(IllegalArgumentException.class,() -> Kit.debug(two,false,true,true));
        reject(IllegalArgumentException.class,() -> Kit.debug(List.of(),true,true,false));
        reject(IllegalArgumentException.class,() -> Kit.sim(Billing.DEFAULT,Map.of(),Kit.Link.ALL,Kit.Finish.RETURN));
        reject(IllegalArgumentException.class,() -> new Kit.Limits("1.2","3").validate(SimRole.SMS));
        reject(IllegalArgumentException.class,() -> new Kit.Limits("0","9").validate(SimRole.DATA));
        var voice = new Workflow.Step(Workflow.Kind.SET_SIM,"1","VOICE","",true);
        var sms = new Workflow.Step(Workflow.Kind.SET_SIM,"2","SMS","",true);
        Program.check(List.of(voice,sms),null);
        reject(IllegalArgumentException.class,() -> Program.check(List.of(voice,sms,voice),null));
        reject(IllegalArgumentException.class,() -> Program.check(List.of(voice,new Workflow.Step(Workflow.Kind.OPEN,"앱","launch","test.app",false)),null));
        passed++;
    }

    private static void backMotion() {
        // Returning from a page or editor must never add a tab-to-tab back step.
        equal(BackMotion.Target.SYSTEM, BackMotion.target(false, false, false));
        equal(BackMotion.Target.EDITOR, BackMotion.target(false, false, true));
        equal(BackMotion.Target.SELECTION, BackMotion.target(false, true, false));
        equal(BackMotion.Target.PAGE, BackMotion.target(true, false, false));
        equal(BackMotion.Target.PAGE, BackMotion.target(true, false, true));
        equal(BackMotion.Target.PAGE, BackMotion.target(true, true, false));
        passed++;
        var drag = new BackMotion(10, false);
        equal(160f, drag.position(720,170,.8f));
        equal(35f, drag.position(720,45,.25f));
        equal(0f, drag.position(720,10,0f));
        equal(720f, drag.position(720,780,1f));
        passed++;
        var right = new BackMotion(990, true);
        equal(158f, right.position(1000,832,.45f));
        equal(80f, right.position(1000,910,.15f));
        equal(0f, right.position(1000,990,0f));
        equal(0f, right.position(0,100,1f));
        equal(250f, new BackMotion(0,true).position(1000,0,.25f));
        equal(250f, new BackMotion(Float.NaN,false).position(1000,Float.NaN,.25f));
        passed++;
        // The right pane may be narrower than the display reporting the touch coordinates.
        for (int width : new int[]{720, 360}) {
            var fromLeft = new BackMotion(10, false);
            var fromRight = new BackMotion(990, true);
            for (int travel : new int[]{0, 120, 70, 0, -4, 320, 780}) {
                float expected = Math.max(0, Math.min(width, travel));
                equal(expected, fromLeft.position(width, 10 + travel, 0f));
                equal(expected, fromRight.position(width, 990 - travel, 0f));
            }
        }
        passed++;
        equal(0,BackMotion.duration(720,0));
        equal(300,BackMotion.duration(720,720));
        equal(190,BackMotion.duration(720,-360));
        passed++;
    }

    private static void trashPolicy() {
        long deleted = Instant.parse("2026-12-31T15:00:00Z").toEpochMilli();
        long boundary = Instant.parse("2027-01-30T15:00:00Z").toEpochMilli();
        var automatic = new TrashPolicy(true,0);
        equal(boundary,automatic.deadline(deleted));
        equal(false,automatic.expired(deleted,boundary-1));
        equal(true,automatic.expired(deleted,boundary));
        passed++;
        var manual = new TrashPolicy(false,deleted);
        equal(Long.MAX_VALUE,manual.deadline(deleted));
        equal(false,manual.expired(deleted,Long.MAX_VALUE));
        var again = new TrashPolicy(true,boundary);
        equal(false,again.expired(deleted,boundary));
        equal(boundary + TrashPolicy.PERIOD,again.deadline(deleted));
        equal(boundary + TrashPolicy.PERIOD + 37,again.deadline(boundary+37));
        passed++;
        var remaining = new java.util.ArrayList<>(List.of("b","d"));
        TrashPolicy.insert(remaining,"a",0);
        TrashPolicy.insert(remaining,"c",2);
        TrashPolicy.insert(remaining,"e",9);
        equal(List.of("a","b","c","d","e"),remaining);
        passed++;
    }

    private static void widgetGrid() {
        var library = List.of("a","b","c","d");
        var selected = Set.of("c","d","deleted");
        var stars = Set.of("b","a");
        equal(List.of("a","b"), WidgetGrid.members(library,selected,stars,true));
        equal(List.of("c","d"), WidgetGrid.members(library,selected,stars,false));
        equal(List.of("d"), WidgetGrid.members(List.of("d"),selected,stars,false));
        equal(List.of(), WidgetGrid.members(library,selected,Set.of(),true));
        passed++;
        equal(false,WidgetGrid.singleLabel(58,52));
        equal(true,WidgetGrid.singleLabel(148,60));
        equal(true,WidgetGrid.singleLabel(128,128));
        equal(false,WidgetGrid.fit(140,60,3,0).header());
        equal(true,WidgetGrid.fit(300,138,3,0).header());
        equal(3,WidgetGrid.fit(300,138,3,0).cols());
        equal(2,WidgetGrid.fit(300,208,6,0).rows());
        passed++;
        for (int w : new int[]{105,138,164,300,420,900}) for (int h : new int[]{42,60,116,138,208,640}) {
            for (int count : new int[]{1,2,3,8,20,57}) {
                int index = 0;
                do {
                    var p = WidgetGrid.fit(w,h,count,index);
                    equal(index,p.first());
                    equal(true,p.end() > index && p.end() <= count);
                    equal(true,p.page() <= p.pages(count));
                    equal(true,p.rows()*p.cols() <= 20);
                    if (p.next()==0) { equal(count,p.end()); break; }
                    equal(p.end(),p.next());
                    index = p.next();
                } while (index<count);
            }
        }
        passed++;
        equal(0,WidgetGrid.fit(280,148,3,12).first());
        var rotated = WidgetGrid.fit(504,272,40,7);
        equal(true,rotated.first()<=7 && rotated.end()>7);
        passed++;
    }

    private static void noticeMotion() {
        equal(NoticeMotion.Axis.NONE,NoticeMotion.axis(1,6,9));
        equal(NoticeMotion.Axis.IGNORE,NoticeMotion.axis(1,-60,9));
        for (int dx : new int[]{-105,105}) {
            var side = NoticeMotion.axis(dx,4,8);
            equal(NoticeMotion.Axis.SIDE,side);
            equal(true,NoticeMotion.dismiss(side,dx,4,320,60,8));
            equal(false,NoticeMotion.dismiss(side,8,4,320,60,8));
        }
        passed++;
        var down = NoticeMotion.axis(2,70,8);
        equal(NoticeMotion.Axis.DOWN,down);
        equal(true,NoticeMotion.dismiss(down,2,70,320,60,8));
        equal(false,NoticeMotion.dismiss(down,2,4,320,60,8));
        equal(false,NoticeMotion.dismiss(down,2,-70,320,60,8));
        passed++;
    }

    private static void actionSearch() {
        equal(true,ActionSearch.matches("배터리", ActionSearch.keywords(Workflow.Source.BATTERY)));
        equal(true,ActionSearch.matches("battery",ActionSearch.keywords(Workflow.Source.BATTERY)));
        equal(true,ActionSearch.matches("와이파이",ActionSearch.keywords(Workflow.Source.WIFI)));
        equal(true,ActionSearch.matches("Wi-Fi", "와이파이 설정"));
        equal(true,ActionSearch.matches("심 사용량",ActionSearch.keywords(Workflow.Source.USAGE_GB)));
        equal(true,ActionSearch.matches("USB ADB","USB 디버깅"));
        equal(false,ActionSearch.matches("   ", "Wi-Fi"));
        equal(false,ActionSearch.matches("심 사용량",ActionSearch.keywords(Workflow.Source.WIFI)));
        passed++;
    }

    private static void shortcutCards() throws Exception {
        var battery = List.of(step(Workflow.Kind.READ,"배터리","BATTERY",""),
                step(Workflow.Kind.IF,"배터리","GE","50"),step(Workflow.Kind.OUTPUT,"배터리","",""),
                step(Workflow.Kind.END,"","",""));
        equal(true, ShortcutOptions.tileEligible(battery));
        equal(List.of(ShortcutOptions.Panel.TILE), ShortcutOptions.panels(battery,false,ShortcutOptions.tileEligible(battery)));
        equal(List.of("배터리  50"),Workflow.run(battery,key -> Workflow.Value.parse(Workflow.Type.NUMBER,"50"),Map.of()).messages());
        equal(List.of(),Workflow.run(battery,key -> Workflow.Value.parse(Workflow.Type.NUMBER,"49"),Map.of()).messages());
        passed++;
        equal(false,ShortcutOptions.tileEligible(List.of()));
        equal(false,ShortcutOptions.tileEligible(battery.subList(0,3)));
        equal(false,ShortcutOptions.tileEligible(List.of(battery.get(0))));
        var sim = new java.util.ArrayList<>(battery);
        sim.add(new Workflow.Step(Workflow.Kind.SET_SIM,"2","","",true));
        equal(true,ShortcutOptions.tileEligible(sim));
        var option = step(Workflow.Kind.ACTION,"wireless",DeviceOption.WIRELESS.id,"off");
        equal(false,ShortcutOptions.tileEligible(List.of(option)));
        equal(true,ShortcutOptions.tileEligible(List.of(option,step(Workflow.Kind.RUN,"wireless","",""))));
        passed++;
        equal(0,LibraryActions.position(LibraryActions.FAVORITES));
        equal(1,LibraryActions.position(1));
        equal(2,LibraryActions.position(2));
        equal(3,LibraryActions.position(LibraryActions.KITS));
        equal(4,LibraryActions.position(3));
        equal("",LibraryActions.automationLabel(false,false,true));
        equal("자동화 꺼짐",LibraryActions.automationLabel(true,false,true));
        equal("자동화 켜짐",LibraryActions.automationLabel(true,true,true));
        equal("자동화 일시 중지",LibraryActions.automationLabel(true,true,false));
        passed++;
        var list = List.of("a","b","c","d","e");
        equal(List.of("b","d","a","c","e"),LibraryActions.move(list,list,Set.of("d","b"),0));
        equal(List.of("c","b","a","d","e"),LibraryActions.move(list,List.of("a","c","e"),Set.of("a","e"),1));
        equal(List.of("b","d","e","a","c"),LibraryActions.move(list,list,Set.of("a","c"),100));
        equal(list,LibraryActions.move(list,list,Set.of(),1));
        passed++;
        equal("공부 복사본 2", LibraryActions.copyTitle("공부",Set.of("공부 복사본")));
        var longTitle = "🌿".repeat(25);
        var copy = LibraryActions.copyTitle(longTitle, Set.of());
        equal(true, copy.length() <= 50 && copy.endsWith(" 복사본"));
        equal(true, LibraryActions.copyTitle(longTitle, Set.of(copy)).endsWith(" 복사본 2"));
        passed++;
        equal(false,LibraryActions.notify(false,true));
        equal(false,LibraryActions.notify(true,false));
        equal(false,LibraryActions.notify(false,false));
        equal(true,LibraryActions.notify(true,true));
        passed++;
    }

    private static void genericEditor() throws Exception {
        var usage = new Workflow.Step(Workflow.Kind.READ,"amount","USAGE_GB","phone",true);
        var pick = step(Workflow.Kind.SET_SIM,"phone","","");
        var phone = step(Workflow.Kind.CONSTANT,"phone","SIM","1");
        var enabled = List.of(phone,usage,pick);
        Program.check(enabled,Trigger.interval(15));
        equal(true,ShortcutOptions.tileEligible(enabled));
        equal(List.of(ShortcutOptions.Panel.RULES,ShortcutOptions.Panel.TILE),ShortcutOptions.panels(enabled,true,true));
        var out = Workflow.run(enabled,new Workflow.Reader() {
            public Workflow.Value read(Workflow.Source source) { throw new AssertionError(); }
            public Workflow.Value read(Workflow.Source source,String arg) {
                equal("1",arg);
                return Workflow.Value.parse(Workflow.Type.NUMBER,"12");
            }
        },Map.of());
        equal(1,out.targetSlot());
        equal("12",out.variables().get("amount").raw());
        reject(IllegalArgumentException.class,() -> Program.check(List.of(usage),null));
        reject(IllegalArgumentException.class,() -> Program.check(List.of(step(Workflow.Kind.CONSTANT,"phone","NUMBER","1"),usage),null));
        equal(false,ShortcutOptions.tileEligible(List.of(usage,pick)));
        passed++;

        SimPolicy.checkWriter(0,true,false);
        SimPolicy.checkWriter(1,true,false);
        SimPolicy.checkWriter(0,false,false);
        reject(IllegalStateException.class,() -> SimPolicy.checkWriter(1,false,false));
        reject(IllegalStateException.class,() -> SimPolicy.checkWriter(2,true,false));
        reject(IllegalStateException.class,() -> SimPolicy.checkWriter(0,true,true));
        SimPolicy.checkInterval(0,100);
        SimPolicy.checkInterval(1000,16000);
        reject(IllegalStateException.class,() -> SimPolicy.checkInterval(1000,15999));
        reject(IllegalStateException.class,() -> SimPolicy.checkInterval(1000,500));
        passed++;

        var trigger = step(Workflow.Kind.READ,"period","NEW_MONTH","");
        var mark = step(Workflow.Kind.MARK,"sample","","");
        var read = step(Workflow.Kind.READ,"done","MARKED","sample");
        for (var single : List.of(trigger,mark,read,usage,pick))
            equal(List.of(),ShortcutOptions.panels(List.of(single),false,false));
        var zone = java.time.ZoneId.of("Asia/Seoul");
        var instant = Instant.parse("2026-12-16T09:40:00Z");
        var starts = List.of("2026-12-15T15:00:00Z","2026-12-13T15:00:00Z","2026-11-30T15:00:00Z","2025-12-31T15:00:00Z","2026-12-11T16:00:00Z");
        var bill = new Billing(1,12,60,zone);
        for (var unit : Workflow.Period.values()) {
            var boundary = Instant.parse(starts.get(unit.ordinal()));
            equal(boundary.getEpochSecond(),unit.start(instant,zone,bill));
            equal(true,unit.start(boundary.minusSeconds(1),zone,bill)<unit.start(boundary,zone,bill));
            equal(true,Workflow.run(List.of(mark.every(unit),read.every(unit)),x->null,Map.of())
                    .variables().get("done").raw().equals("true"));
            equal(unit,Program.duplicate(List.of(trigger.every(unit)),0).get(1).period());
        }
        equal("mark/id/sample",Workflow.Period.PROFILE.key("id","sample"));
        equal("false",Workflow.run(List.of(mark.every(Workflow.Period.WEEK),read.every(Workflow.Period.DAY)),
                x->Workflow.Value.parse(Workflow.Type.BOOLEAN,"false"),Map.of()).variables().get("done").raw());
        passed++;

        var option = step(Workflow.Kind.ACTION,"rotate",DeviceOption.ROTATION.id,"on");
        var run = step(Workflow.Kind.RUN,"rotate","","");
        var open = step(Workflow.Kind.OPEN,"demo","launch","example.app");
        var restore = RestorePolicy.block(open,RestorePolicy.EXIT);
        var program = List.of(option,run,open,restore);
        equal(true,RestorePolicy.canAttach(List.of(option,run,open),2,RestorePolicy.EXIT));
        equal(false,RestorePolicy.canAttach(List.of(open),0,RestorePolicy.EXIT));
        equal(false,RestorePolicy.canAttach(program,2,RestorePolicy.EXIT_NEXT));
        Program.check(program,null);
        equal(RestorePolicy.EXIT,Workflow.run(program,x->null,Map.of()).destination().restore());
        equal("example.app",AppOpenPolicy.target(program));
        equal(true,ShortcutOptions.access(program,true,true).contains(ShortcutOptions.Access.STATISTICS));
        reject(IllegalArgumentException.class,() -> Program.check(List.of(option,run,restore,open),null));
        reject(IllegalArgumentException.class,() -> Program.check(List.of(option,run,open,restore,restore),null));
        reject(IllegalArgumentException.class,() -> Program.check(program,Trigger.interval(15)));
        var condition=step(Workflow.Kind.IF,"period","EQ","true");
        var end=step(Workflow.Kind.END,"","","");
        var otherwise=step(Workflow.Kind.ELSE,"","","");
        equal(false,RestorePolicy.canAttach(List.of(trigger,condition,option,run,otherwise,open,end),5,RestorePolicy.EXIT));
        equal(false,RestorePolicy.canAttach(List.of(trigger,condition,option,run,end,open),5,RestorePolicy.EXIT));
        equal(true,RestorePolicy.canAttach(List.of(trigger,condition,option,run,open,end),4,RestorePolicy.EXIT));
        passed++;

        var start=step(Workflow.Kind.ACTION,"app","launch","example.app");
        var last=step(Workflow.Kind.RUN,"app","","");
        var off1=step(Workflow.Kind.ACTION,"one",DeviceOption.WIRELESS.id,"off");
        var off2=step(Workflow.Kind.ACTION,"two",DeviceOption.USB.id,"off");
        var first=step(Workflow.Kind.RUN,"one","","");
        var second=step(Workflow.Kind.RUN,"two","","");
        var old=List.of(start.restoring(RestorePolicy.EXIT_NEXT),off1,first,off2,second,last);
        var separate=List.of(start,off1,first,off2,second,last,RestorePolicy.block(start,RestorePolicy.EXIT_NEXT));
        for (var flow : List.of(old,separate)) {
            new AutomationRule("r","id",null,"example.app").validate(flow);
            equal(true,AppOpenPolicy.matches("example.app",Workflow.run(flow,x->null,Map.of())));
            equal(true,ShortcutOptions.access(flow,true,true).contains(ShortcutOptions.Access.NEXT));
        }
        equal(Program.targets(old),Program.targets(separate));
        equal(Workflow.run(old,x->null,Map.of()).destination(),Workflow.run(separate,x->null,Map.of()).destination());
        passed++;
    }

    private static void contextualOptions() {
        var clock = List.of(step(Workflow.Kind.READ, "시간", "HOUR", ""));
        equal(Set.of(),ShortcutOptions.access(clock,false,false));
        equal(List.of(),ShortcutOptions.panels(clock,false,false));
        equal(List.of(ShortcutOptions.Panel.RULES), ShortcutOptions.panels(clock,true,false));
        equal(Set.of(ShortcutOptions.Access.NOTIFICATIONS,ShortcutOptions.Access.APP_USAGE),
                ShortcutOptions.access(clock,true,false));
        passed++;
        var usage = List.of(step(Workflow.Kind.READ, "양","USAGE_GB","main"));
        equal(List.of(),ShortcutOptions.panels(usage,false,false));
        equal(Set.of(ShortcutOptions.Access.STATISTICS),ShortcutOptions.access(usage,false,true));
        equal(Set.of(ShortcutOptions.Access.SHIZUKU),ShortcutOptions.access(usage,false,false));
        equal(Set.of(),ShortcutOptions.access(List.of(step(Workflow.Kind.READ,"역할","MAIN_SIM","")),false,false));
        passed++;
        var opt = step(Workflow.Kind.ACTION,"테스트",DeviceOption.USB.id,"off");
        var run = step(Workflow.Kind.RUN,"테스트","","");
        equal(Set.of(),ShortcutOptions.access(List.of(opt),false,true));
        equal(Set.of(ShortcutOptions.Access.SYSTEM_WRITE),ShortcutOptions.access(List.of(opt,run),false,true));
        var target = step(Workflow.Kind.OPEN,"앱","launch","example.app").restoring(RestorePolicy.EXIT);
        var restore = List.of(opt,run,target);
        equal(List.of(ShortcutOptions.Panel.TILE),ShortcutOptions.panels(restore,false,true));
        equal(Set.of(ShortcutOptions.Access.SYSTEM_WRITE,ShortcutOptions.Access.STATISTICS,ShortcutOptions.Access.NOTIFICATIONS),
                ShortcutOptions.access(restore,false,false));
        passed++;
    }

    private static void smartData() throws Exception {
        var period = new Trigger(Trigger.Mode.SMART, 120, "복귀", "", "", false);
        var legacy = List.of(step(Workflow.Kind.CONSTANT, "a", "NUMBER", "15"),
                step(Workflow.Kind.CONSTANT, "b", "NUMBER", "100"),
                step(Workflow.Kind.MONTHLY_SIM, "a", "b", ""));
        var steps = Workflow.migrateCycle(legacy);
        Program.check(steps, period);
        equal(List.of("복귀"), SmartPolicy.marks(steps));
        equal(120, period.minutes());
        equal("복귀", period.key());
        reject(IllegalArgumentException.class, () -> new Trigger(Trigger.Mode.SMART, 1, "", "", "", false));
        reject(IllegalArgumentException.class, () -> SmartPolicy.validate(steps, "not found"));
        reject(IllegalArgumentException.class, () -> Program.check(
                List.of(step(Workflow.Kind.READ, "pct", "BATTERY", "")), period));
        passed++;
        var vars = new java.util.HashMap<String,Workflow.Value>();
        vars.put("a", Workflow.Value.parse(Workflow.Type.NUMBER,"15"));
        vars.put("b", Workflow.Value.parse(Workflow.Type.NUMBER,"100"));
        vars.put(steps.get(0).first(), Workflow.Value.parse(Workflow.Type.NUMBER,"13.75"));
        vars.put(steps.get(1).first(), Workflow.Value.parse(Workflow.Type.NUMBER,"1.5"));
        equal(1250000000L, SmartPolicy.threshold(steps,vars));
        vars.put(steps.get(0).first(), Workflow.Value.parse(Workflow.Type.NUMBER,"15"));
        equal(98500000000L, SmartPolicy.threshold(steps,vars));
        vars.put("b",Workflow.Value.parse(Workflow.Type.NUMBER,"1.501"));
        equal(SmartPolicy.MIN, SmartPolicy.threshold(steps,vars));
        vars.put("b",Workflow.Value.parse(Workflow.Type.NUMBER,"1"));
        equal(SmartPolicy.DEFAULT,SmartPolicy.threshold(steps,vars));
        passed++;
        var plain = List.of(step(Workflow.Kind.READ, "bytes","MAIN_BYTES",""),
                step(Workflow.Kind.IF,"bytes","GE","6000000"),step(Workflow.Kind.END,"","",""));
        var data = Map.of("bytes",Workflow.Value.parse(Workflow.Type.NUMBER,"500000"));
        equal(5500000L,SmartPolicy.threshold(plain,data));
        var strict = List.of(plain.get(0),step(Workflow.Kind.IF,"bytes","GT","500000"),plain.get(2));
        equal(SmartPolicy.MIN,SmartPolicy.threshold(strict,data));
        equal(4500000L,SmartPolicy.remaining(5500000L,100,1000100));
        equal(5500000L,SmartPolicy.remaining(5500000L,100,0));
        equal(SmartPolicy.MIN,SmartPolicy.remaining(5500000L,100,99999999));
        passed++;
        equal(false,SmartPolicy.due(1900,1,1,1000,120,500,501,100,false));
        equal(true,SmartPolicy.due(1900,1,1,1000,120,500,501,100,true));
        equal(true,SmartPolicy.due(1900,1,1,1000,120,500,600,100,false));
        equal(true,SmartPolicy.due(8200,1,1,1000,120,-1,-1,100,false));
        equal(true,SmartPolicy.due(1900,2,1,1000,120,500,501,100,false));
        equal(false,SmartPolicy.due(1900,1,1,1000,120,500,10,100,false));
        passed++;
        var feb = new Billing(1,31,0,SimPolicy.ZONE);
        var instant = Instant.parse("2028-02-28T14:59:59Z");
        equal(instant.getEpochSecond()+1, feb.nextCycle(instant));
        equal(feb.nextCycle(instant), feb.cycle(instant.plusSeconds(1)));
        equal(Instant.parse("2028-03-30T15:00:00Z").getEpochSecond(),feb.nextCycle(instant.plusSeconds(1)));
        passed++;
    }

    private static void independentRules() throws Exception {
        var a = AutomationRule.legacy("s", Trigger.interval(15), "");
        var b = AutomationRule.legacy("watch", null, "example.reader");
        equal("s", a.id());
        equal("watch", b.id());
        equal(true, b.app());
        equal(null, AutomationRule.legacy("none", null, ""));
        reject(IllegalArgumentException.class, () -> new AutomationRule("r","s",null,""));
        reject(IllegalArgumentException.class, () -> new AutomationRule("r","s",Trigger.interval(15),"bad"));
        passed++;
        var c = new AutomationRule("c","s",Trigger.interval(30),"");
        var all = AutomationRule.replace(List.of(a,b),null,c,1);
        equal(List.of(a,c,b), all);
        reject(IllegalArgumentException.class, () -> AutomationRule.replace(all,null,
                new AutomationRule("copy","s",new Trigger(Trigger.Mode.INTERVAL,15,"", "EQ","ignored",true),""),0));
        var changed = new AutomationRule("c","s",null,"example.music");
        var updated = AutomationRule.replace(all,c,changed,0);
        equal(List.of(a,changed,b),updated);
        var after = AutomationRule.replace(updated,changed,null,0);
        equal(List.of(a,b),after);
        equal(updated,AutomationRule.replace(after,null,changed,1));
        reject(IllegalArgumentException.class, () -> AutomationRule.replace(after,changed,null,0));
        passed++;
        var active = Set.of("s","watch","c","missing");
        var on = new ShortcutAccess(Set.of());
        var off = on.withEnabled("s",false);
        equal(Set.of("s","c"),AutomationRule.runnable(all,active,on,false));
        equal(Set.of("s"),AutomationRule.runnable(updated,active,on,false));
        equal(Set.of("c","watch"),AutomationRule.runnable(updated,active,on,true));
        equal(Set.of(),AutomationRule.runnable(updated,active,off,false));
        equal(Set.of("watch"),AutomationRule.runnable(updated,active,off,true));
        passed++;
        var read = step(Workflow.Kind.READ,"level","BATTERY","");
        changed.validate(List.of(read));
        var watchVar = new AutomationRule("d","s",new Trigger(Trigger.Mode.CHANGE,0,"level","","",false),"");
        watchVar.validate(List.of(read));
        reject(IllegalArgumentException.class, () -> watchVar.validate(List.of(step(Workflow.Kind.READ,"other","BATTERY",""))));
        reject(IllegalArgumentException.class, () -> changed.validate(List.of(new Workflow.Step(Workflow.Kind.SET_SIM,"2","","",true))));
        reject(IllegalArgumentException.class, () -> changed.validate(List.of(step(Workflow.Kind.ACTION,"rotation",DeviceOption.ROTATION.id,""),
                step(Workflow.Kind.RUN,"rotation","",""))));
        passed++;
    }

    private static void customProfiles() throws Exception {
        var alt = new Billing(1,31,90,SimPolicy.ZONE);
        equal(alt,Billing.of(List.of(alt.step())));
        equal(2,alt.share());
        equal(1,alt.slot("main"));
        equal(2,alt.slot("2"));
        equal(5L,alt.bytes(new SimPolicy.Usage(12,5),"main"));
        equal(12L,alt.bytes(new SimPolicy.Usage(12,5),"share"));
        reject(IllegalArgumentException.class, () -> new Billing(3,2,10,SimPolicy.ZONE));
        reject(IllegalArgumentException.class, () -> new Billing(2,0,1,SimPolicy.ZONE));
        reject(IllegalArgumentException.class, () -> new Billing(2,4,1440,SimPolicy.ZONE));
        passed++;
        for (String date : List.of("2024-02-28T16:30:00Z","2026-02-27T16:30:00Z","2026-03-30T16:30:00Z")) {
            var at = Instant.parse(date);
            equal(at.getEpochSecond(),alt.cycle(at));
            equal(true,alt.cycle(at.minusSeconds(1)) < alt.cycle(at));
            equal(alt.cycle(at),alt.cycle(at.plusSeconds(1)));
            equal(SimPolicy.cycle(at),Billing.DEFAULT.cycle(at));
        }
        passed++;
        var variable = step(Workflow.Kind.READ,"main","MAIN_SIM","");
        equal(List.of("1","2"),Billing.targets(List.of()));
        equal(List.of("1","2"),Billing.targets(List.of(Billing.DEFAULT.step(),new Workflow.Step(Workflow.Kind.READ,"n","USAGE_GB","main",true))));
        equal(List.of("1","2","main","share"),Billing.targets(List.of(variable)));
        equal(true,Billing.usesAliases(List.of(step(Workflow.Kind.READ,"usage","USAGE_GB","share"))));
        equal(false,Billing.usesAliases(List.of(step(Workflow.Kind.SET_SIM,"share","",""))));
        equal(true,Billing.usesAliases(List.of(new Workflow.Step(Workflow.Kind.SET_SIM,"main","","",true))));
        var use = step(Workflow.Kind.SET_SIM,"main","","");
        var program = List.of(alt.step(),variable,use);
        Program.check(program,null);
        equal(1,Workflow.run(program,s -> null,Map.of()).targetSlot());
        equal(2,Workflow.run(List.of(variable,use),s -> null,Map.of()).targetSlot());
        reject(IllegalArgumentException.class, () -> Program.check(List.of(variable,alt.step()),null));
        reject(IllegalArgumentException.class, () -> Program.check(List.of(alt.step(),alt.step()),null));
        passed++;
        var explicit = List.of(new Workflow.Step(Workflow.Kind.SET_SIM,"2","","",true));
        equal(2,Workflow.run(List.of(alt.step(),explicit.get(0)),s -> null,Map.of()).targetSlot());
        equal(1,Workflow.run(List.of(alt.step(),Billing.DEFAULT.byRole(explicit).get(0)),s -> null,Map.of()).targetSlot());
        var preset = Workflow.migrateCycle(List.of(step(Workflow.Kind.CONSTANT,"main","NUMBER","15"),
                step(Workflow.Kind.CONSTANT,"share","NUMBER","100"),step(Workflow.Kind.MONTHLY_SIM,"main","share","")));
        for (var bill : List.of(alt,Billing.DEFAULT)) {
            var list = Billing.DEFAULT.byRole(preset);
            list.add(0,bill.step());
            Program.check(list,null);
            var flags = new java.util.HashSet<String>();
            for (var example : new int[][]{{14,0,0,0},{15,0,0,bill.share()},{18,100,0,bill.main()},{19,100,0,0},{0,0,1,bill.main()}}) {
                if (example[2] == 1) flags.clear();
                var result = Workflow.run(list, new Workflow.Reader() {
                    public Workflow.Value read(Workflow.Source source) { throw new AssertionError(); }
                    public Workflow.Value read(Workflow.Source source, String arg) {
                        return switch(source) {
                            case USAGE_GB -> Workflow.Value.parse(Workflow.Type.NUMBER, Integer.toString(example[bill.slot(arg)==bill.main()?0:1]));
                            case MARKED -> Workflow.Value.parse(Workflow.Type.BOOLEAN, Boolean.toString(flags.contains(arg)));
                            case NEW_MONTH -> Workflow.Value.parse(Workflow.Type.BOOLEAN, Boolean.toString(example[2]!=0));
                            default -> throw new AssertionError();
                        };
                    }
                },Map.of());
                equal(example[3]==0 ? null : example[3],result.targetSlot());
                flags.addAll(result.marks());
            }
        }
        passed++;
    }

    private static void appOpen() throws Exception {
        var wifi = step(Workflow.Kind.ACTION, "무선", DeviceOption.WIRELESS.id, "off");
        var usb = step(Workflow.Kind.ACTION, "USB", DeviceOption.USB.id, "off");
        var runWifi = step(Workflow.Kind.RUN, "무선", "", "");
        var runUsb = step(Workflow.Kind.RUN, "USB", "", "");
        var app = step(Workflow.Kind.ACTION, "첫화면", "launch", "example.reader").restoring(RestorePolicy.EXIT_NEXT);
        var run = step(Workflow.Kind.RUN, "첫화면", "", "");
        var program = List.of(app, wifi, runWifi, usb, runUsb, run);
        var result = Workflow.run(program, src -> null, Map.of());
        var watched = AutomationRule.legacy("watch", null, "example.reader");
        watched.validate(program);
        equal(List.of("example.reader"), watched.packages());
        var multi = new AutomationRule("group","watch",null,List.of("example.reader","example.video"));
        multi.validate(program);
        equal(true, watched.overlaps(multi));
        reject(IllegalArgumentException.class, () -> AutomationRule.replace(List.of(watched), null, multi, 0));
        reject(IllegalArgumentException.class, () -> new AutomationRule("r","a",null,List.of("a","a")));
        reject(IllegalArgumentException.class, () -> new AutomationRule("r","a",null,List.of("a","")));
        var other = AppOpenPolicy.observed(multi, "example.reader","example.video",result);
        equal(true,AppOpenPolicy.matches("example.video",other));
        equal(result.settings(), other.settings());
        equal("example.reader",result.destination().third());
        equal(null,AppOpenPolicy.observed(multi,"example.reader","example.external",result));
        equal(null,AppOpenPolicy.observed(multi,"example.video","example.reader",result));
        equal(null,AppOpenPolicy.observed(watched,"example.reader","example.video",result));
        passed++;
        reject(IllegalArgumentException.class, () -> new AutomationRule("s","app",null,"example.other").validate(program));
        reject(IllegalArgumentException.class, () -> new AutomationRule("s","app",Trigger.interval(15),"").validate(program));
        equal("example.reader", AppOpenPolicy.target(program));
        equal(true, AppOpenPolicy.matches("example.reader",result));
        equal(false, AppOpenPolicy.matches("example.other",result));
        equal(false, AppOpenPolicy.matches("example.reader",Workflow.run(List.of(usb,runUsb), src -> null, Map.of())));
        passed++;
        equal("", AppOpenPolicy.target(List.of(app.restoring(RestorePolicy.MANUAL_NEXT), wifi, runWifi, usb, runUsb, run)));
        equal("", AppOpenPolicy.target(List.of(app.restoring(RestorePolicy.NONE), wifi, runWifi, usb, runUsb, run)));
        var rotate = step(Workflow.Kind.ACTION,"회전",DeviceOption.ROTATION.id,"on");
        var runRotation = step(Workflow.Kind.RUN,"회전","","");
        var second = step(Workflow.Kind.OPEN,"사진","launch","example.photo").restoring(RestorePolicy.EXIT);
        equal("example.photo", AppOpenPolicy.target(List.of(rotate,runRotation,second)));
        equal("", AppOpenPolicy.target(List.of(step(Workflow.Kind.ACTION,"회전",DeviceOption.ROTATION.id,""),runRotation,second)));
        equal("", AppOpenPolicy.target(List.of(step(Workflow.Kind.SET_SIM,"1","",""),second)));
        passed++;
        equal(false, AppOpenPolicy.fresh(2000,2000,1999,2010));
        equal(false, AppOpenPolicy.fresh(2000,1990,2000,2020));
        equal(false, AppOpenPolicy.fresh(2000,1980,1990,4501));
        equal(false, AppOpenPolicy.fresh(2000,1980,1990,1999));
        equal(true, AppOpenPolicy.fresh(2000,1980,1990,2110));
        passed++;
    }

    private static void shortcutAccess() {
        var defaults = new ShortcutAccess(Set.of());
        var scheduled = Set.of("monthly", "other");
        var watched = Set.of("pay");
        var manual = Set.<String>of();
        equal(true, defaults.allows("new"));
        equal(true, defaults.allows("legacy"));
        equal(scheduled, defaults.runnable(scheduled));
        equal(watched, defaults.runnable(watched));
        passed++;

        var pause = defaults.withEnabled("monthly", false).withEnabled("pay", false);
        equal(Set.of("other"), pause.runnable(scheduled));
        equal(Set.of(), pause.runnable(watched));
        equal(true, pause.allows("manual"));
        reject(IllegalStateException.class, () -> pause.requireEnabled("pay"));
        equal(true, defaults.allows("monthly"));
        passed++;

        var restored = new ShortcutAccess(pause.paused()).withEnabled("monthly", true);
        equal(scheduled, restored.runnable(scheduled));
        equal(Set.of(), restored.runnable(watched));
        equal(watched, restored.withEnabled("pay", true).runnable(watched));
        equal(Set.of(), restored.withEnabled("manual", false).withEnabled("manual", true).runnable(manual));
        equal(restored, restored.withEnabled("monthly", true));
        passed++;
    }

    private static void navigation() {
        for (int window : new int[] {1890, 2448, 2449, 3200}) {
            for (int inset : new int[] {0, 64}) {
                int pane = MenuMotion.libraryWidth(window, inset, 221, 21);
                equal(window / 2, inset + 221 + pane + 21);
            }
        }
        passed++;
        // A long jump and a reversal must never light up an intermediate or stale tab.
        equal(0f, MenuMotion.emphasis(1, 1f, false));
        equal(0f, MenuMotion.emphasis(3, 1f, true));
        equal(0f, MenuMotion.emphasis(3, 2.5f, true));
        equal(.5f, MenuMotion.emphasis(3, 2.75f, true));
        equal(0f, MenuMotion.emphasis(3, 2.75f, false));
        equal(1f, MenuMotion.emphasis(2, 2f, true));
        passed++;
        for (float density : new float[]{1f, 2.25f, 2.625f, 3.5f}) {
            int pad = Math.round(MenuMotion.INSET_DP*density);
            int w = Math.round(MenuMotion.LENGTH_DP*density);
            int h = Math.round(MenuMotion.THICKNESS_DP*density);
            equal(Math.round(5*density), pad);
            equal(w, MenuMotion.width(density, w+Math.round(90*density), 0, 0f));
            equal(h/2f, MenuMotion.capsuleRadius(w, h));
            equal(h/2f, MenuMotion.capsuleRadius(h, w));
            equal(h/2f, MenuMotion.capsuleRadius(h-2*pad, (w-2*pad)/5) + pad);
            equal(true, (w-2*pad)/5 >= h-2*pad);
            equal(true, h-2*pad >= Math.round(48*density));
        }
        passed++;
        equal(false, MenuMotion.rail(555,876));
        equal(false, MenuMotion.rail(821,1088));
        equal(true, MenuMotion.rail(1088,821));
        equal(false, MenuMotion.rail(820,380));
        equal(false, MenuMotion.rail(640,640));
        passed++;
        var scroll = new MenuMotion(2, false);
        equal(true, scroll.gesture(550, 490, 560, -61));
        equal(true, scroll.gesture(640, 550, 560, -91));
        equal(true, scroll.gesture(560, 640, 560, 0));
        equal(true, scroll.gesture(525, 560, 560, -16));
        equal(false, scroll.gesture(500, 525, 560, 25));
        passed++;
    }

    private static void homePins() {
        var app = step(Workflow.Kind.ACTION, "실행", "launch", "example.target");
        var runApp = step(Workflow.Kind.RUN, "실행", "", "");
        var wifi = step(Workflow.Kind.ACTION, "무선", DeviceOption.WIRELESS.id, "off");
        var usb = step(Workflow.Kind.ACTION, "USB", DeviceOption.USB.id, "off");
        var runWifi = step(Workflow.Kind.RUN, "무선", "", "");
        var runUsb = step(Workflow.Kind.RUN, "USB", "", "");
        var pay = List.of(app.restoring(RestorePolicy.EXIT_NEXT), wifi, runWifi, usb, runUsb, runApp);
        equal(true, HomePolicy.eligible(pay));
        equal("example.target", HomePolicy.launcher(pay));
        equal(true, HomePolicy.eligible(List.of(wifi, runWifi)));
        equal("", HomePolicy.launcher(List.of(wifi, runWifi)));
        passed++;
        var other = step(Workflow.Kind.OPEN, "다른 앱", "launch", "other.target");
        equal(true, HomePolicy.eligible(List.of(other)));
        equal("other.target", HomePolicy.launcher(List.of(app, other)));
        equal("", HomePolicy.launcher(List.of(app, runApp, other)));
        equal("", HomePolicy.launcher(List.of(step(Workflow.Kind.OPEN, "설정", "details", "other.target"))));
        passed++;
        equal(false, HomePolicy.eligible(List.of()));
        equal(false, HomePolicy.eligible(List.of(app)));
        equal(false, HomePolicy.eligible(List.of(runApp)));
        equal(false, HomePolicy.eligible(List.of(step(Workflow.Kind.SET_SIM, "1", "", ""), other)));
        equal(false, HomePolicy.eligible(List.of(step(Workflow.Kind.MONTHLY_SIM, "a", "b", ""), other)));
        equal(false, HomePolicy.eligible(List.of(app.restoring(RestorePolicy.EXIT_NEXT), runApp)));
        passed++;
    }

    private static void menuMotion() {
        for (float density : new float[]{1, 1.5f, 2.625f, 3}) {
            var motion = new MenuMotion(density, false);
            int limit = Math.round(14 * density);
            equal(false, motion.update(limit-1, 0));
            equal(true, motion.update(limit, limit-1));
            equal(true, motion.update(limit-2, limit));
            equal(true, motion.update(limit+1, limit-2));
            equal(false, motion.update(1, limit+1));
            equal(true, motion.update(limit+3, 1));
            equal(false, motion.update(0, limit+3));
            for (int dp : new int[]{280, 320, 344, 360, 412, 520, 599}) {
                int available = Math.round(dp*density);
                for (int i=0; i<=10; i++) {
                    int gap = dp < 316 ? 0 : Math.round(66*density*(1f-i/10f));
                    int width = MenuMotion.width(density, available, gap, i/10f);
                    equal(true, width >= Math.round(250*density) && width+gap <= available);
                }
            }
        }
        passed++;
    }

    private static void restoreOnExit() throws Exception {
        var wifi = step(Workflow.Kind.ACTION, "wifi", DeviceOption.WIRELESS.id, "off");
        var usb = step(Workflow.Kind.ACTION, "usb", DeviceOption.USB.id, "off");
        var open = step(Workflow.Kind.ACTION, "앱", "launch", "local.example");
        var launch = open.restoring(RestorePolicy.EXIT_NEXT);
        var a = step(Workflow.Kind.RUN, "wifi", "", "");
        var b = step(Workflow.Kind.RUN, "usb", "", "");
        var c = step(Workflow.Kind.RUN, "앱", "", "");
        var steps = List.of(launch, wifi, a, usb, b, c);
        Program.check(steps, null);
        var result = Workflow.run(steps, src -> null, Map.of());
        equal(launch, result.destination());
        equal(List.of(wifi, usb), result.settings());
        equal(RestorePolicy.NONE, open.restore());
        equal(true, result.destination().restore().pauseNext);
        equal(true, result.destination().restore().automatic);
        equal(false, RestorePolicy.MANUAL.automatic);
        passed++;

        // Neither an old close, another UID/process nor an OS reclamation may resume debugging.
        for (var record : List.of(new RestorePolicy.Exit("primary", 11, 99, true),
                new RestorePolicy.Exit("primary", 11, 100, true), new RestorePolicy.Exit("primary", 11, 301, true),
                new RestorePolicy.Exit("primary", 11, 140, false), new RestorePolicy.Exit("primary:worker", 11, 150, true),
                new RestorePolicy.Exit("primary", 12, 170, true)))
            equal(false, RestorePolicy.closed(record, "primary", 11, 100, 300));
        equal(true, RestorePolicy.closed(new RestorePolicy.Exit("primary", 11, 101, true), "primary", 11, 100, 300));
        passed++;

        // Every combination of initial and current USB/wireless states. Already-off settings
        // and user changes to untouched settings are never turned on/off during restoration.
        for (int original=0;original<=DeviceOption.DEBUG;original++) {
            int applied = launch.restore().desired(result.settings(), original);
            equal(0, applied);
            var state = new RestorePolicy.Snapshot(DeviceOption.DEBUG, original, applied);
            for (int current=0;current<=DeviceOption.DEBUG;current++) {
                int change = state.pending(current);
                equal(current == 0, state.held(current));
                equal(original & ~current, change);
                equal(0, state.pending(current | change));
            }
        }
        reject(IllegalArgumentException.class, () -> new RestorePolicy.Snapshot(1, 3, 0));
        passed++;

        var invalid = open.restoring(RestorePolicy.EXIT_NEXT);
        reject(IllegalArgumentException.class, () -> Program.check(steps, Trigger.interval(15)));
        reject(IllegalArgumentException.class, () -> Program.check(List.of(invalid, c), null));
        reject(IllegalArgumentException.class, () -> Program.check(List.of(wifi, a, invalid, c), null));
        reject(IllegalArgumentException.class, () -> Program.check(List.of(usb.restoring(RestorePolicy.EXIT), b), null));
        reject(IllegalArgumentException.class, () -> Program.check(List.of(wifi, a, usb, b, invalid), null));
        var toggle = step(Workflow.Kind.ACTION, "wifi", DeviceOption.WIRELESS.id, "");
        reject(IllegalArgumentException.class, () -> Program.check(List.of(toggle, a, usb, b, invalid, c), null));
        passed++;

        // Editor drafts retain the policy and existing shortcuts remain opt-in.
        var history = new EditHistory();
        var original = List.of(open, wifi, a, usb, b, c);
        history.reset("key", original);
        history.change(steps);
        history.undo();
        equal(false, RestorePolicy.configured(history.current));
        history.redo();
        equal(steps, history.current);
        equal(RestorePolicy.EXIT_NEXT, Program.duplicate(steps, 0).get(1).restore());
        passed++;

        var rotation = step(Workflow.Kind.ACTION, "rotate", DeviceOption.ROTATION.id, "on");
        var turn = step(Workflow.Kind.RUN, "rotate", "", "");
        var app = step(Workflow.Kind.OPEN, "앱 2", "launch", "local.another").restoring(RestorePolicy.EXIT);
        Program.check(List.of(rotation, turn, app), null);
        equal(DeviceOption.ROTATION.bit(), app.restore().desired(List.of(rotation), 0));
        reject(IllegalArgumentException.class, () -> Program.check(List.of(wifi, a, rotation, turn, app), null));
        passed++;
    }

    private static void separateDebugControls() throws Exception {
        int debug = DeviceOption.DEBUG, other = DeviceOption.ROTATION.bit();
        class Endpoint implements DeviceOption.Batch {
            final int allowed;
            int state, calls;
            boolean fail;
            Endpoint(int allowed) { this.allowed = allowed; }
            public int read(int mask) {
                if (mask == 0 || (mask & ~allowed) != 0) throw new AssertionError();
                calls++;
                return state & mask;
            }
            public int change(int mask, int before, int target) throws Exception {
                equal(before,read(mask));
                if (fail) throw new IOException("denied");
                state = (state & ~mask) | target;
                return read(mask);
            }
        }
        var local = new Endpoint(debug);
        var remote = new Endpoint(other);
        var split = new DeviceOption.Split(local,remote);
        remote.fail = true;
        for (int mask : List.of(DeviceOption.USB.bit(), DeviceOption.WIRELESS.bit(), debug)) {
            equal(0,split.read(mask));
            equal(mask,split.change(mask,0,mask));
            equal(mask,split.read(mask));
            equal(0,split.change(mask,mask,0));
        }
        equal(0,remote.calls);
        reject(IllegalArgumentException.class, () -> split.change(debug,0,other));
        reject(IllegalArgumentException.class, () -> split.read(0));
        passed++;
        reject(IOException.class, () -> split.change(debug | other,0,debug | other));
        equal(0,local.state);
        remote.fail = false;
        local.fail = true;
        reject(IOException.class, () -> split.change(debug | other,0,debug | other));
        equal(0,split.read(debug | other));
        local.fail = false;
        equal(debug | other,split.change(debug | other,0,debug | other));
        equal(debug | other,split.read(debug | other));
        passed++;
    }

    private static void localSimLines() {
        var lines = new SimPolicy.Lines(4,5,5,SIMS);
        lines.verifyPair(5,4);
        equal(lines, device(4).lines());
        equal(false, lines.equals(device(5).lines()));
        equal(false, lines.equals(new SimPolicy.Lines(4,4,5,SIMS)));
        reject(IllegalStateException.class, () -> lines.verifyPair(4,5));
        reject(IllegalStateException.class, () -> new SimPolicy.Lines(4,5,5,Map.of(1,4,2,-1)).subId(2));
        reject(IllegalStateException.class, () -> new SimPolicy.Lines(4,5,5,Map.of(1,4,2,4)).verifyPair(4,4));
        passed++;
    }

    private static void settingsThenOpen() throws Exception {
        var wireless = step(Workflow.Kind.ACTION, "wireless", DeviceOption.WIRELESS.id, "off");
        var usb = step(Workflow.Kind.ACTION, "usb", DeviceOption.USB.id, "off");
        var clock = step(Workflow.Kind.ACTION, "clock", "launch", "com.android.deskclock");
        var runWireless = step(Workflow.Kind.RUN, "wireless", "", "");
        var runUsb = step(Workflow.Kind.RUN, "usb", "", "");
        var runClock = step(Workflow.Kind.RUN, "clock", "", "");
        var open = step(Workflow.Kind.OPEN, "타이머", "timers", "com.android.deskclock");
        var path = List.of(wireless, runWireless, usb, runUsb, clock, runClock);
        Program.check(path, null);
        var result = Workflow.run(path, src -> null, Map.of());
        equal(clock, result.destination());
        equal(List.of(wireless, usb), result.settings());
        for (int before = 0; before <= DeviceOption.DEBUG; before++)
            equal(0, DeviceOption.desired(result.settings(), before));
        equal(false, DeviceOption.only(Program.targets(path)));
        passed++;

        var test = step(Workflow.Kind.READ, "charging", "CHARGING", "");
        var when = step(Workflow.Kind.IF, "charging", "EQ", "true");
        var end = step(Workflow.Kind.END, "", "", "");
        var branch = List.of(usb, test, when, runUsb, end, open);
        Program.check(branch, Trigger.interval(15));
        for (var charging : List.of("true", "false")) {
            var selected = Workflow.run(branch, src -> Workflow.Value.parse(Workflow.Type.BOOLEAN, charging), Map.of());
            equal(open, selected.destination());
            equal(charging.equals("true") ? List.of(usb) : List.of(), selected.settings());
        }
        passed++;

        var sim = new Workflow.Step(Workflow.Kind.SET_SIM, "1", "", "", true);
        for (var invalid : List.of(List.of(usb, open, runUsb),
                List.of(usb, runUsb, open, open), List.of(usb, runUsb, sim),
                List.of(usb, runUsb, open, sim), List.of(usb, test, when, open, end, runUsb))) {
            reject(IllegalArgumentException.class, () -> Program.check(invalid, null));
            reject(IllegalArgumentException.class, () -> Workflow.run(invalid,
                    src -> Workflow.Value.parse(Workflow.Type.BOOLEAN, "true"), Map.of()));
        }
        passed++;
    }

    private static void optionFlows() throws Exception {
        var wifi = step(Workflow.Kind.ACTION,"wifi",DeviceOption.WIRELESS.id,"");
        var usb = step(Workflow.Kind.ACTION,"usb",DeviceOption.USB.id,"");
        var a = step(Workflow.Kind.RUN,"wifi","","");
        var b = step(Workflow.Kind.RUN,"usb","","");
        var pair = List.of(wifi,a,usb,b);
        Program.check(pair,Trigger.interval(15));
        var result = Workflow.run(pair,src -> null,Map.of());
        equal(null,result.destination());
        equal(List.of(wifi,usb),result.settings());
        equal(DeviceOption.DEBUG,DeviceOption.mask(result.settings()));
        for (int i = 0; i < 4; i++) {
            equal(i == 0 ? 3 : 0, DeviceOption.desired(result.settings(),i));
            equal(i == 0 ? 3 : 0, DeviceOption.desired(List.of(usb,wifi),i));
            equal(2, DeviceOption.desired(List.of(step(Workflow.Kind.ACTION,"usb",usb.second(),"on"),
                    step(Workflow.Kind.ACTION,"wifi",wifi.second(),"off")),i));
        }
        equal(2,DeviceOption.desired(List.of(usb),0));
        equal(0,DeviceOption.desired(List.of(usb),2));
        equal(1,DeviceOption.desired(List.of(wifi),0));
        equal(0,DeviceOption.desired(List.of(wifi),1));
        passed++;
        var conditional = List.of(wifi,usb,step(Workflow.Kind.READ,"enabled","DEVICE_FLAG",usb.second()),
                step(Workflow.Kind.IF,"enabled","EQ","true"),a,step(Workflow.Kind.END,"","",""),b);
        Program.check(conditional,Trigger.interval(15));
        for (var value : List.of("true","false")) {
            var active = Workflow.run(conditional,src -> Workflow.Value.parse(Workflow.Type.BOOLEAN,value),Map.of());
            equal(value.equals("true") ? 3 : 2,DeviceOption.mask(active.settings()));
        }
        for (var bad : List.of(List.of(wifi,a,a),List.of(wifi,step(Workflow.Kind.OPEN,"app","launch","clock"),a),
                List.of(usb,b,new Workflow.Step(Workflow.Kind.SET_SIM,"1","","",true)))) {
            reject(IllegalArgumentException.class, () -> Program.check(bad,null));
            reject(IllegalArgumentException.class, () -> Workflow.run(bad,src -> null,Map.of()));
        }
        passed++;
        class Mock implements DeviceOption.Access {
            int state, writes, fail = -1;
            public int read(int mask) { return state & mask; }
            public void set(DeviceOption option, boolean enabled) throws Exception {
                if (++writes == fail) throw new IOException("policy");
                if (enabled) state |= option.bit(); else state &= ~option.bit();
            }
            public void settle() {}
        }
        var mock = new Mock();
        equal(3,DeviceOption.apply(mock,3,0,3));
        equal(0,DeviceOption.apply(mock,3,3,0));
        mock.fail = 6;
        reject(IllegalStateException.class, () -> DeviceOption.apply(mock,3,0,3));
        equal(0,mock.state);
        reject(IllegalStateException.class, () -> DeviceOption.apply(mock,3,1,3));
        reject(IllegalArgumentException.class, () -> DeviceOption.apply(mock,0,0,0));
        reject(IllegalArgumentException.class, () -> DeviceOption.apply(mock,1,0,3));
        equal(7,mock.writes);
        passed++;
        var h = new EditHistory();
        h.reset("one",List.of(wifi,a));
        var initial = h.current;
        h.change(pair);
        h.undo();
        equal(initial,h.current);
        equal(true,h.canRedo());
        h.redo();
        equal(pair,h.current);
        h.undo();
        h.change(List.of());
        equal(false,h.canRedo());
        equal(List.of(wifi,a),initial);
        h.reset("next",List.of());
        equal(false,h.canUndo());
        passed++;
    }

    private static void editorSafety() throws Exception {
        var read = step(Workflow.Kind.READ, "level", "BATTERY", "");
        var print = step(Workflow.Kind.OUTPUT, "level", "", "");
        var when = step(Workflow.Kind.IF, "level", "GE", "15");
        var end = step(Workflow.Kind.END, "", "", "");
        var otherwise = step(Workflow.Kind.ELSE, "", "", "");
        Program.check(List.of(read, when, print, end), Trigger.interval(15));
        reject(IllegalArgumentException.class, () -> Program.check(List.of(when, read, end), null));
        reject(IllegalArgumentException.class, () -> Program.check(List.of(read, read), null));
        reject(IllegalArgumentException.class, () -> Program.check(List.of(read, end, when), null));
        reject(IllegalArgumentException.class, () -> Program.check(List.of(read, when, otherwise, otherwise, end), null));
        reject(IllegalArgumentException.class, () -> Program.check(List.of(read, step(Workflow.Kind.SET_SIM, "level", "", "")), null));
        var copy = Program.duplicate(List.of(read, when, print, end), 0);
        Program.check(copy, null);
        equal("level 2", copy.get(1).first());
        equal("level 3", Program.duplicate(copy, 0).get(1).first());
        equal("level", copy.get(2).first());
        reject(IllegalArgumentException.class, () -> Program.check(Program.duplicate(
                java.util.Collections.nCopies(64,read), 0), null));
        String full = "가".repeat(40);
        equal(40, Program.unique(List.of(step(Workflow.Kind.CONSTANT, full, "TEXT","x")), full).length());
        passed++;
        var flag = step(Workflow.Kind.READ,"wifi","WIFI","");
        var cond = step(Workflow.Kind.IF,"wifi","EQ","true");
        var trigger = new Trigger(Trigger.Mode.CHANGE,0,"level","","",false);
        Program.check(List.of(flag, cond, read, print, end), null);
        reject(IllegalArgumentException.class, () -> Program.check(List.of(flag, cond, read, end, print), null));
        reject(IllegalArgumentException.class, () -> Program.check(List.of(flag, cond, read, otherwise, print, end), null));
        reject(IllegalArgumentException.class, () -> Program.check(List.of(flag, cond, read, end), trigger));
        reject(IllegalArgumentException.class, () -> Program.check(List.of(read, flag,
                new Workflow.Step(Workflow.Kind.IF,"wifi","EQ","level",true),end), null));
        var converted = Workflow.migrateCycle(List.of(step(Workflow.Kind.CONSTANT,"main","NUMBER","15"),
                step(Workflow.Kind.CONSTANT,"share","NUMBER","100"), step(Workflow.Kind.MONTHLY_SIM,"main","share","")));
        Program.check(converted,Trigger.interval(15));
        Program.check(Program.duplicate(converted,0), Trigger.interval(15));
        passed++;
    }

    private static void executableVariables() throws Exception {
        var app = step(Workflow.Kind.ACTION, "clock", "timers", "com.android.deskclock");
        var run = step(Workflow.Kind.RUN, "clock", "", "");
        var adb = step(Workflow.Kind.ACTION, "debug", Program.ADB, "");
        var toggle = step(Workflow.Kind.RUN, "debug", "", "");
        var end = step(Workflow.Kind.END,"","","");
        var flow = List.of(app, adb, step(Workflow.Kind.READ,"wifi","WIFI",""),
                step(Workflow.Kind.IF,"wifi","EQ","true"),run,step(Workflow.Kind.ELSE,"","",""),toggle,end);
        Program.check(flow, null);
        equal(List.of(app,adb), Program.targets(flow));
        equal(null,Workflow.run(List.of(app),src -> null,Map.of()).destination());
        equal(Workflow.Type.ACTION,Workflow.run(List.of(app),src -> null,Map.of()).variables().get("clock").type());
        equal(app, Workflow.run(flow, src -> Workflow.Value.parse(Workflow.Type.BOOLEAN,"true"),Map.of()).destination());
        equal(List.of(adb), Workflow.run(flow, src -> Workflow.Value.parse(Workflow.Type.BOOLEAN,"false"),Map.of()).settings());
        equal(true,Program.wireless(adb));
        equal(false,Program.wireless(app));
        equal(false,Program.wireless(step(Workflow.Kind.OPEN, "fake", Program.ADB, "")));
        passed++;
        reject(IllegalArgumentException.class, () -> Program.check(List.of(run,app),null));
        reject(IllegalArgumentException.class, () -> Program.check(List.of(app,run,run),null));
        reject(IllegalArgumentException.class, () -> Program.check(List.of(app,run,
                new Workflow.Step(Workflow.Kind.SET_SIM,"1","","",true)),null));
        reject(IllegalArgumentException.class, () -> Workflow.run(List.of(app,
                step(Workflow.Kind.SAVE,"clock","persist","")),src -> null,Map.of()));
        reject(IllegalArgumentException.class, () -> Workflow.run(List.of(
                step(Workflow.Kind.CONSTANT,"clock","TEXT","debug"), run),src -> null, Map.of()));
        passed++;
    }

    private static void ordinarySteps() throws Exception {
        var old = List.of(step(Workflow.Kind.CONSTANT, "a", "NUMBER", "15"),
                step(Workflow.Kind.CONSTANT, "b", "NUMBER", "100"),
                step(Workflow.Kind.MONTHLY_SIM, "a", "b", ""));
        var program = Workflow.expand(old);
        equal(11, program.size());
        equal(program, Workflow.expand(program));
        equal(0L, program.stream().filter(s -> s.kind() == Workflow.Kind.MONTHLY_SIM).count());
        var snapshot = device(5);
        var state = SimPolicy.start(snapshot, 1, new SimPolicy.Usage(0, 0), LIMITS);
        long[][] checks = {{MAIN_LIMIT - 1, 0, 0}, {MAIN_LIMIT, 0, 1},
                {MAIN_LIMIT, SHARE_LIMIT - 1, 1}, {MAIN_LIMIT, SHARE_LIMIT, 2}, {MAIN_LIMIT + 1, SHARE_LIMIT, 2}};
        int changes = 0;
        for (long[] example : checks) {
            var result = Workflow.run(program, new Workflow.Reader() {
                public Workflow.Value read(Workflow.Source source) { throw new AssertionError(); }
                public Workflow.Value read(Workflow.Source source, String slot) {
                    equal(Workflow.Source.USAGE_GB, source);
                    return Workflow.Value.parse(Workflow.Type.NUMBER, java.math.BigDecimal.valueOf(
                            slot.equals("2") ? example[0] : example[1], 9).toPlainString());
                }
            }, Map.of());
            equal(example[2] == 0 ? null : (int) example[2], result.targetSlot());
            var plan = SimPolicy.planTarget(state, snapshot, 1, new SimPolicy.Usage(example[0], example[1]), result.targetSlot());
            if (plan.needsSwitch()) changes++;
            state = plan.next();
            snapshot = device(state.phase() == SimPolicy.Phase.SHARE ? 4 : 5);
        }
        equal(2, changes);
        equal(SimPolicy.Phase.LIMITED, state.phase());
        equal(false, SimPolicy.planTarget(state, snapshot, 1, state.usage(), 1).needsSwitch());
        equal(SimPolicy.Phase.MAIN, SimPolicy.planTarget(state, snapshot, 2, new SimPolicy.Usage(0, 0), 1).next().phase());
        passed++;
    }

    private static void destinationBranches() throws Exception {
        var page = step(Workflow.Kind.OPEN, "알람 목록", "alarms", "clock");
        var flow = List.of(step(Workflow.Kind.READ, "version", "APP_VERSION", "clock"),
                step(Workflow.Kind.IF, "version", "EQ", "1.2"), page, step(Workflow.Kind.END, "", "", ""));
        equal(page, Workflow.run(flow, source -> Workflow.Value.parse(Workflow.Type.TEXT, "1.2"), Map.of()).destination());
        equal(null, Workflow.run(flow, source -> Workflow.Value.parse(Workflow.Type.TEXT, "1.3"), Map.of()).destination());
        reject(IllegalArgumentException.class, () -> Workflow.run(List.of(page, page), source -> null, Map.of()));
        reject(IllegalArgumentException.class, () -> Workflow.run(List.of(page,
                new Workflow.Step(Workflow.Kind.SET_SIM, "1", "", "", true)), source -> null, Map.of()));
        passed++;
    }

    private static void variableTriggers() throws Exception {
        var condition = new Trigger(Trigger.Mode.MATCH, 0, "배터리", "LE", "한도", true);
        var changed = new Trigger(Trigger.Mode.CHANGE, 0, "배터리", "", "", false);
        var threshold = Workflow.Value.parse(Workflow.Type.NUMBER, "20");
        var high = Map.of("배터리", Workflow.Value.parse(Workflow.Type.NUMBER, "21"), "한도", threshold);
        var low = Map.of("배터리", threshold, "한도", threshold);
        equal(false, condition.check(high, null).fire());
        equal(true, condition.check(low, "false").fire());
        equal(false, condition.check(low, "true").fire());
        equal(true, condition.check(low, condition.check(high, "true").sample()).fire());
        equal(false, changed.check(low, null).fire());
        equal(false, changed.check(low, changed.check(low, null).sample()).fire());
        equal(true, changed.check(high, changed.check(low, null).sample()).fire());
        reject(IllegalArgumentException.class, () -> condition.check(Map.of(), null));
        var text = new Trigger(Trigger.Mode.MATCH, 0, "배터리", "GE", "아님", false);
        reject(IllegalArgumentException.class, () -> text.check(high, null));
        passed++;
    }

    private static void calendarTriggers() {
        equal("45분마다", Trigger.interval(45).label());
        reject(IllegalArgumentException.class, () -> Trigger.interval(14));
        var utc = new Trigger(Trigger.Mode.DAILY, 540, "", "", "", false, java.time.ZoneId.of("UTC"));
        equal(false,utc.due(Instant.parse("2026-12-01T00:00:00Z"),0));
        equal(true,utc.due(Instant.parse("2026-12-01T09:00:00Z"),0));
        passed++;
        var daily = new Trigger(Trigger.Mode.DAILY, 540, "", "", "", false);
        var nine = Instant.parse("2026-12-01T00:00:00Z");
        equal(false, daily.due(nine.minusSeconds(1), nine.minusSeconds(86400).getEpochSecond()));
        equal(true, daily.due(nine, nine.minusSeconds(86400).getEpochSecond()));
        equal(false, daily.due(nine.plusSeconds(3600), nine.getEpochSecond()));
        equal(true, daily.due(nine.plusSeconds(86401), nine.getEpochSecond()));
        equal(false, Trigger.interval(60).due(nine.plusSeconds(3599), nine.getEpochSecond()));
        equal(true, Trigger.interval(60).due(nine.plusSeconds(3600), nine.getEpochSecond()));
        passed++;
    }

    private static void cycleWithVariables() throws Exception {
        var old = List.of(step(Workflow.Kind.CONSTANT, "a", "NUMBER", "15"),
                step(Workflow.Kind.CONSTANT, "b", "NUMBER", "100"),
                step(Workflow.Kind.MONTHLY_SIM, "a", "b", ""));
        var program = Workflow.migrateCycle(Workflow.expand(old));
        equal(program, Workflow.migrateCycle(old));
        equal(20, program.size());
        equal(0L, program.stream().filter(s -> s.kind() == Workflow.Kind.MONTHLY_SIM).count());
        var marks = new java.util.HashSet<String>();
        long[][] samples = {{0,0,0,0},{0,15,0,1},{0,20,99,1},{0,20,100,2},{0,25,0,0},{1,0,0,2},{0,0,0,0},{0,15,0,1}};
        for (long[] sample : samples) {
            if (sample[0] == 1) marks.clear();
            var result = Workflow.run(program, new Workflow.Reader() {
                public Workflow.Value read(Workflow.Source source) { throw new AssertionError(); }
                public Workflow.Value read(Workflow.Source source, String arg) {
                    return switch (source) {
                        case NEW_MONTH -> Workflow.Value.parse(Workflow.Type.BOOLEAN, Boolean.toString(sample[0] != 0));
                        case MARKED -> Workflow.Value.parse(Workflow.Type.BOOLEAN, Boolean.toString(marks.contains(arg)));
                        case USAGE_GB -> Workflow.Value.parse(Workflow.Type.NUMBER, Long.toString(sample[arg.equals("2") ? 1 : 2]));
                        default -> throw new AssertionError();
                    };
                }
            }, Map.of());
            equal(sample[3] == 0 ? null : (int) sample[3], result.targetSlot());
            marks.addAll(result.marks());
        }
        passed++;
    }

    private static void fromEmpty() throws Exception {
        var userProgram = List.of(step(Workflow.Kind.READ, "power", "CHARGING", ""),
                step(Workflow.Kind.IF, "power", "EQ", "true"),
                step(Workflow.Kind.SAVE, "power", "wasCharging", ""),
                step(Workflow.Kind.OUTPUT, "power", "", ""), step(Workflow.Kind.END, "", "", ""));
        var result = Workflow.run(userProgram, source -> Workflow.Value.parse(Workflow.Type.BOOLEAN, "true"), Map.of());
        equal("true", result.saved().get("wasCharging").raw());
        equal(null, result.targetSlot());
        equal(null, result.monthly());
        equal(List.of("power  참"), result.messages());
        passed++;
    }

    private static void nextCycle() {
        long december = Instant.parse("2026-11-30T15:00:00Z").getEpochSecond();
        long january = Instant.parse("2026-12-31T15:00:00Z").getEpochSecond();
        equal(december, SimPolicy.cycle(Instant.ofEpochSecond(january - 1)));
        equal(january, SimPolicy.cycle(Instant.ofEpochSecond(january)));
        var share = SimPolicy.start(device(4), december, new SimPolicy.Usage(16_000_000_000L, 200), LIMITS);
        var reset = SimPolicy.plan(share, device(4), january, new SimPolicy.Usage(0, 0), LIMITS);
        equal(SimPolicy.Phase.MAIN, reset.next().phase());
        equal(true, reset.needsSwitch());
        passed++;
    }

    private static void thresholdsAndStickyReturn() {
        var main = SimPolicy.start(device(5), 0, new SimPolicy.Usage(0, 0), LIMITS);
        var below = SimPolicy.plan(main, device(5), 0, new SimPolicy.Usage(MAIN_LIMIT - 1, 0), LIMITS);
        equal(false, below.needsSwitch());
        var share = SimPolicy.plan(below.next(), device(5), 0, new SimPolicy.Usage(MAIN_LIMIT, 0), LIMITS);
        equal(true, share.needsSwitch());
        equal(SimPolicy.Phase.SHARE, share.next().phase());
        var shareBelow = SimPolicy.plan(share.next(), device(4), 0,
                new SimPolicy.Usage(MAIN_LIMIT, SHARE_LIMIT - 1), LIMITS);
        equal(false, shareBelow.needsSwitch());
        var limited = SimPolicy.plan(shareBelow.next(), device(4), 0,
                new SimPolicy.Usage(MAIN_LIMIT, SHARE_LIMIT), LIMITS);
        equal(true, limited.needsSwitch());
        equal(SimPolicy.Phase.LIMITED, limited.next().phase());
        var stay = SimPolicy.plan(limited.next(), device(5), 0,
                new SimPolicy.Usage(MAIN_LIMIT + 1, SHARE_LIMIT), LIMITS);
        equal(false, stay.needsSwitch());
        passed++;
    }

    private static void simPreconditions() {
        var usage = new SimPolicy.Usage(12, 1);
        var main = SimPolicy.start(device(5), 3600, usage, LIMITS);
        reject(IllegalStateException.class, () -> SimPolicy.plan(main, device(4), 3600, usage, LIMITS));
        reject(IllegalStateException.class, () -> SimPolicy.plan(main, device(5), 0, usage, LIMITS));
        reject(IllegalStateException.class, () -> SimPolicy.plan(main, device(5), 3600, new SimPolicy.Usage(11, 1), LIMITS));
        var busy = new SimPolicy.Snapshot(5, 5, 5, 5, false, SIMS);
        reject(IllegalStateException.class, () -> SimPolicy.plan(main, busy, 3600, usage, LIMITS));
        var changed = new SimPolicy.Snapshot(5, 5, 5, 5, true, Map.of(1, 9, 2, 5));
        reject(IllegalStateException.class, () -> SimPolicy.plan(main, changed, 3600, usage, LIMITS));
        equal(false, SimPolicy.confirmed(new SimPolicy.Snapshot(4, 4, 4, 5, true, SIMS), 4, 5, 5));
        equal(false, SimPolicy.confirmed(new SimPolicy.Snapshot(4, 5, 5, 5, true, SIMS), 4, 5, 5));
        equal(true, SimPolicy.confirmed(device(4), 4, 5, 5));
        passed++;
    }

    private static void historyFilter() throws IOException {
        String sample = """
                Dev stats:
                  ident=[{type=0, metered=true, subId=5, transports={0}}]
                    NetworkStatsHistory: bucketDuration=3600
                      st=3600 rb=1000 rp=1 tb=1000 tp=1 op=0
                Xt stats:
                  ident=[{type=0, metered=true, subId=5, transports={0}}]
                    NetworkStatsHistory: bucketDuration=3600
                      st=0 rb=500 rp=1 tb=600 tp=1 op=0
                      st=3600 rb=20 rp=1 tb=30 tp=1 op=0
                  ident=[{type=0, metered=false, subId=5, transports={0}}]
                    NetworkStatsHistory: bucketDuration=3600
                      st=3600 rb=999 rp=1 tb=999 tp=1 op=0
                  ident=[{type=0, metered=true, subId=4, transports={0}}]
                    NetworkStatsHistory: bucketDuration=3600
                      st=3600 rb=5 rp=1 tb=7 tp=1 op=0
                UID stats:
                  ident=[{type=0, metered=true, subId=5, transports={0}}]
                    NetworkStatsHistory: bucketDuration=3600
                      st=3600 rb=20 rp=1 tb=30 tp=1 op=0
                """;
        var value = UsageHistory.read(new BufferedReader(new StringReader(sample)), 5, 4, 3600);
        equal(new SimPolicy.Usage(50, 12), value);
        reject(IOException.class, () -> UsageHistory.read(new BufferedReader(new StringReader(sample)), 5, 4, 3601));
        passed++;
    }

    private static void ambiguousHistory() {
        String sample = """
                Xt stats:
                  ident=[{type=0, metered=true, subId=5, transports={0}}, {type=0, metered=true, subId=4, transports={0}}]
                    NetworkStatsHistory: bucketDuration=3600
                      st=3600 rb=20 rp=1 tb=30 tp=1 op=0
                """;
        reject(IOException.class, () -> UsageHistory.read(new BufferedReader(new StringReader(sample)), 5, 4, 3600));
        passed++;
    }

    private static void typedConditions() throws Exception {
        var result = Workflow.run(List.of(
                step(Workflow.Kind.READ, "battery", "BATTERY", ""),
                step(Workflow.Kind.CONSTANT, "limit", "NUMBER", "50"),
                new Workflow.Step(Workflow.Kind.IF, "battery", "GE", "limit", true),
                step(Workflow.Kind.OUTPUT, "battery", "", ""),
                step(Workflow.Kind.ELSE, "", "", ""),
                step(Workflow.Kind.OUTPUT, "limit", "", ""),
                step(Workflow.Kind.END, "", "", "")),
                source -> Workflow.Value.parse(Workflow.Type.NUMBER, "90"), Map.of());
        equal(List.of("battery  90"), result.messages());
        passed++;
    }

    private static void skipInactiveReads() throws Exception {
        var result = Workflow.run(List.of(
                step(Workflow.Kind.CONSTANT, "wifi", "BOOLEAN", "false"),
                step(Workflow.Kind.IF, "wifi", "EQ", "true"),
                step(Workflow.Kind.READ, "restricted", "DATA_SIM", ""),
                step(Workflow.Kind.ELSE, "", "", ""),
                step(Workflow.Kind.OUTPUT, "wifi", "", ""),
                step(Workflow.Kind.END, "", "", "")), source -> { throw new AssertionError("unexpected privileged read"); }, Map.of());
        equal(List.of("wifi  거짓"), result.messages());
        passed++;
    }

    private static void persistentOutputAndSim() throws Exception {
        var result = Workflow.run(List.of(
                step(Workflow.Kind.CONSTANT, "target", "SIM", "2"),
                step(Workflow.Kind.SAVE, "target", "last_target", ""),
                step(Workflow.Kind.READ, "stored", "SAVED", "last_target"),
                step(Workflow.Kind.SET_SIM, "stored", "", "")), source -> { throw new AssertionError(); }, Map.of());
        equal(2, result.targetSlot());
        equal(Workflow.Value.parse(Workflow.Type.SIM, "2"), result.saved().get("last_target"));
        passed++;
    }

    private static void invalidBlocks() {
        reject(IllegalArgumentException.class, () -> Workflow.validate(List.of(step(Workflow.Kind.END, "", "", ""))));
        reject(IllegalArgumentException.class, () -> Workflow.run(List.of(
                step(Workflow.Kind.CONSTANT, "text", "TEXT", "2"),
                step(Workflow.Kind.SET_SIM, "text", "", "")), source -> { throw new AssertionError(); }, Map.of()));
        reject(IllegalArgumentException.class, () -> Workflow.run(List.of(
                step(Workflow.Kind.CONSTANT, "target", "SIM", "1"),
                step(Workflow.Kind.SET_SIM, "target", "", ""),
                step(Workflow.Kind.SET_SIM, "target", "", "")), source -> { throw new AssertionError(); }, Map.of()));
        passed++;
    }

    private static void monthlyLimitsFromVariables() throws Exception {
        var config = Workflow.run(List.of(
                step(Workflow.Kind.CONSTANT, "main", "NUMBER", "12.5"),
                step(Workflow.Kind.CONSTANT, "share", "NUMBER", "100"),
                step(Workflow.Kind.MONTHLY_SIM, "main", "share", "")),
                source -> { throw new AssertionError(); }, Map.of());
        equal(new SimPolicy.Limits(12_500_000_000L, 100_000_000_000L), config.monthly());
        var state = SimPolicy.start(device(5), 0, new SimPolicy.Usage(0, 0), config.monthly());
        equal(SimPolicy.Phase.SHARE, SimPolicy.plan(state, device(5), 0,
                new SimPolicy.Usage(12_500_000_000L, 0), config.monthly()).next().phase());
        passed++;
    }

    private static SimPolicy.Snapshot device(int data) {
        return new SimPolicy.Snapshot(data, data, 5, 5, true, SIMS);
    }

    private static Workflow.Step step(Workflow.Kind kind, String first, String second, String third) {
        return new Workflow.Step(kind, first, second, third, false);
    }

    private static void equal(Object expected, Object actual) {
        if (!java.util.Objects.equals(expected, actual)) throw new AssertionError(expected + " != " + actual);
    }

    interface Check { void run() throws Exception; }

    private static void reject(Class<? extends Exception> expected, Check check) {
        try { check.run(); }
        catch (Exception error) {
            if (expected.isInstance(error)) return;
            throw new AssertionError(error);
        }
        throw new AssertionError("Expected " + expected.getSimpleName());
    }
}
