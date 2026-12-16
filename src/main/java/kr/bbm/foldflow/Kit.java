package kr.bbm.foldflow;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import static kr.bbm.foldflow.Workflow.*;

/** A kit only expands local input to ordinary editable steps. There is no kit runtime. */
final class Kit {
    enum Link { INDEPENDENT, ANY, ALL }
    enum Finish { RETURN, KEEP, REPORT }
    record Limits(String main, String other) {
        void validate(SimRole role) {
            for (String raw : List.of(main,other)) {
                if (!raw.matches("[0-9]{1,7}(\\.[0-9]{1,3})?") || new BigDecimal(raw).signum() <= 0 ||
                        (role == SimRole.SMS && raw.contains(".")))
                    throw new IllegalArgumentException(role.label + " 한도를 양수로 입력하세요. 문자는 정수만 가능해요.");
            }
        }
    }
    record Plan(List<Step> steps, Trigger trigger, List<String> apps) {
        Plan {
            apps = List.copyOf(apps);
            steps = List.copyOf(steps);
            new AutomationRule("preview","draft",trigger,apps).validate(steps);
        }
    }
    static Plan debug(List<String> packages, boolean usb, boolean wireless, boolean next) {
        if (packages.isEmpty()) throw new IllegalArgumentException("앱을 하나 이상 선택하세요.");
        if (!usb && !wireless || next && !(usb && wireless))
            throw new IllegalArgumentException("디버깅 종류를 선택하세요. Shizuku-Next 일시 중지에는 두 항목이 필요해요.");
        var k = new Kit();
        if (usb) k.disable(DeviceOption.USB);
        if (wireless) k.disable(DeviceOption.WIRELESS);
        var launch = new Step(Kind.ACTION,"기본 앱","launch",packages.get(0),false);
        k.steps.add(launch);
        k.add(Kind.RUN,launch.first());
        k.steps.add(RestorePolicy.block(launch,next ? RestorePolicy.EXIT_NEXT : RestorePolicy.EXIT));
        return new Plan(k.steps,null,packages);
    }
    private void disable(DeviceOption opt) {
        steps.add(new Step(Kind.ACTION,opt.label,opt.id,"off",false));
        add(Kind.RUN,opt.label);
    }

    static Plan sim(Billing billing, Map<SimRole,Limits> limits, Link link, Finish finish) {
        if (limits.isEmpty()) throw new IllegalArgumentException("전환할 항목을 선택하세요.");
        var k = new Kit();
        k.steps.add(billing.step());
        k.read("기본 회선", Source.MAIN_SIM,"");
        k.read("보조 회선", Source.SHARE_SIM,"");
        k.read("새 주기", Source.NEW_MONTH,"");
        var roles = new ArrayList<SimRole>();
        for (var r : SimRole.values()) if (limits.containsKey(r)) {
            roles.add(r);
            var cap = limits.get(r);
            cap.validate(r);
            for (var side : List.of("기본","보조")) {
                k.steps.add(new Step(Kind.READ,side+r.label,r.source.name(),side+" 회선",true));
                k.steps.add(new Step(Kind.CONSTANT,side+r.label+" 한도","NUMBER",side.equals("기본") ? cap.main : cap.other,false));
            }
        }
        k.test("새 주기",true);
        k.route(roles,"기본");
        k.add(Kind.ELSE,"");
        if (roles.size()==1 || link==Link.INDEPENDENT)
            for (var r : roles) k.cycle(List.of(r),link,finish);
        else k.cycle(roles,link,finish);
        k.end();
        var trigger = roles.equals(List.of(SimRole.DATA)) ?
                new Trigger(Trigger.Mode.SMART,120,"데이터 완료","","",false) : Trigger.interval(15);
        return new Plan(k.steps,trigger,List.of());
    }

    private final List<Step> steps = new ArrayList<>();
    private void add(Kind kind, String first) { steps.add(new Step(kind,first,"","",false)); }
    private void read(String name, Source s, String arg) { steps.add(new Step(Kind.READ,name,s.name(),arg,false)); }
    private void end() { add(Kind.END,""); }
    private void test(String name,boolean value) { steps.add(new Step(Kind.IF,name,"EQ",String.valueOf(value),false)); }
    private void reached(String name) { steps.add(new Step(Kind.IF,name,"GE",name+" 한도",true)); }
    private void route(List<SimRole> roles, String side) {
        for (var r : roles) steps.add(new Step(Kind.SET_SIM,side+" 회선",r.code(),"",false));
    }
    private void group(List<SimRole> roles,String side,Link link) {
        String key = side+" 한도 도달";
        for (var r : roles) {
            reached(side+r.label);
            if (link==Link.ANY) { add(Kind.MARK,key); end(); }
        }
        if (link==Link.ALL) {
            add(Kind.MARK,key);
            for (var unused : roles) end();
        }
        read(key,Source.MARKED,key);
    }
    private void threshold(List<SimRole> roles, String side) {
        if (roles.size()==1) reached(side+roles.get(0).label);
        else test(side+" 한도 도달",true);
    }
    private void cycle(List<SimRole> roles, Link link, Finish finish) {
        String done = (roles.size()==1 ? roles.get(0).label : "함께")+" 완료";
        read(done,Source.MARKED,done);
        test(done,false);
        if (roles.size()>1) {
            group(roles,"기본",link);
            group(roles,"보조",link);
        }
        // An already exhausted secondary must never be chosen on first run.
        threshold(roles,"보조");
        if (finish==Finish.RETURN) route(roles,"기본");
        if (finish==Finish.REPORT) for (var r : roles) add(Kind.OUTPUT,"보조"+r.label);
        add(Kind.MARK,done);
        add(Kind.ELSE,"");
        threshold(roles,"기본");
        route(roles,"보조");
        end(); end(); end();
    }
}
