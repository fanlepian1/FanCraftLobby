package cn.fancraft.lobby.engine;

import cn.fancraft.lobby.api.StoredValue;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import static cn.fancraft.lobby.engine.Program.Rule;

final class Conditions {
    private final Map<String,Object> definitions;
    private final Set<String> items;
    private final Map<String,Rule> cache=new HashMap<>();
    private final Set<String> resolving=new LinkedHashSet<>();
    Conditions(Map<String,Object> definitions,Set<String> items) {
        this.definitions=definitions;
        this.items=items;
    }

    Rule compile(Object source,int depth) {
        if (depth>16) throw new IllegalArgumentException("条件嵌套超过 16 层");
        if (source instanceof String id) {
            if (!definitions.containsKey(id)) throw new IllegalArgumentException("未知条件 "+id);
            if (!resolving.add(id)) throw new IllegalArgumentException("条件循环 "+resolving+" -> "+id);
            Rule rule=cache.get(id);
            if (rule==null) {
                rule=compile(definitions.get(id),depth+1);
                cache.put(id,rule);
            }
            resolving.remove(id);
            return rule;
        }
        Fields f=new Fields(source,"condition");
        String type=f.string("type");
        ZoneId zone=Set.of("time","weekday","date").contains(type) && f.has("timezone")?
                ZoneId.of(f.string("timezone")):null;
        Rule rule=switch (type) {
            case "permission" -> {
                String node=f.node();
                yield run -> run.authorized(node);
            }
            case "and","or" -> {
                boolean and=type.equals("and");
                List<Rule> children=f.list("conditions").stream().map(c -> compile(c,depth+1)).toList();
                yield run -> {
                    boolean unknown=false;
                    for (Rule child:children) {
                        var value=child.test(run);
                        if (value==null) unknown=true;
                        else if (value!=and) return value;
                    }
                    return unknown?null:Boolean.valueOf(and);
                };
            }
            case "at-least" -> {
                var rules=f.list("conditions").stream().map(c->compile(c,depth+1)).toList();
                if (!(f.take("count") instanceof Integer min) || min<1 || min>rules.size())
                    throw f.bad("count 超出条件数");
                yield run->{
                    int yes=0,unknown=0;
                    for (var child:rules) {
                        var match=child.test(run);
                        if (match==null) unknown++;
                        else if (match && ++yes>=min) return true;
                    }
                    return yes+unknown>=min?null:Boolean.FALSE;
                };
            }
            case "not" -> {
                Rule child=compile(f.take("condition"),depth+1);
                yield run -> {
                    Boolean value=child.test(run);
                    return value==null?null:Boolean.valueOf(!value);
                };
            }
            case "time" -> {
                var from=LocalTime.parse(f.string("from"));
                var until=LocalTime.parse(f.string("until"));
                yield run -> {
                    var time=run.time(zone).toLocalTime();
                    return from.isBefore(until)?!time.isBefore(from) && time.isBefore(until):
                            !time.isBefore(from) || time.isBefore(until);
                };
            }
            case "weekday" -> {
                var day=DayOfWeek.valueOf(f.string("day").toUpperCase(Locale.ROOT));
                yield run -> run.time(zone).getDayOfWeek()==day;
            }
            case "date" -> {
                var date=LocalDate.parse(f.string("date"));
                yield run -> run.time(zone).toLocalDate().equals(date);
            }
            case "chance" -> {
                double probability=f.number("probability");
                if (probability<0 || probability>1) throw f.bad("概率须在 0～1");
                String key=f.or("key",Double.toString(probability));
                yield run -> run.roll(key)<probability;
            }
            case "cooldown" -> {
                String key=StoredValue.key(f.string("key"));
                yield run -> run.available(key);
            }
            case "server-online" -> {
                String server=f.string("server");
                if (!server.matches("[a-z][a-z0-9_-]{0,47}")) throw f.bad("非法子服 ID");
                yield run -> run.read("online:"+server) instanceof Boolean value?value:null;
            }
            case "server-access" -> {
                String server=f.string("server"),state=f.string("state");
                if (!server.matches("[a-z][a-z0-9_-]{0,47}") ||
                        !Set.of("READY","FULL","MAINTENANCE","WHITELIST","DENIED","PENDING","OFFLINE","REQUIRED","BUSY").contains(state))
                    throw f.bad("无效子服或状态");
                yield run->compare(run.read("server_"+server+"_access"),"eq",state);
            }
            case "holding" -> {
                String id=f.string("item");
                if (!items.contains(id)) throw f.bad("未知物品 "+id);
                yield run->id.equals(run.read("hand"));
            }
            case "region" -> {
                if (f.has("id")) {
                    var id=TravelPlan.id(f.string("id"));
                    yield run -> run.read("regions") instanceof String names?Arrays.asList(names.split(",")).contains(id):null;
                }
                var a=HubPlan.point(f.take("from"));
                var b=HubPlan.point(f.take("to"));
                yield run->{
                    if (!(run.read("x") instanceof Number x) || !(run.read("y") instanceof Number y)
                            || !(run.read("z") instanceof Number z)) return null;
                    return between(x.doubleValue(),a.x(),b.x()) && between(y.doubleValue(),a.y(),b.y())
                            && between(z.doubleValue(),a.z(),b.z());
                };
            }
            case "extension" -> {
                String provider=f.string("provider"),key=StoredValue.key(f.string("name"));
                var input=Values.compile(f.has("input")?f.take("input"):"",this,depth+1);
                yield run->run.extensionCondition(provider,key,input.get(run));
            }
            case "distance" -> {
                double x=f.number("x"),y=f.number("y"),z=f.number("z"),radius=f.number("radius");
                if (radius<0 || radius>30000000) throw f.bad("非法距离");
                yield run -> {
                    if (!(run.read("x") instanceof Number px) || !(run.read("y") instanceof Number py)
                            || !(run.read("z") instanceof Number pz)) return null;
                    return Math.hypot(Math.hypot(px.doubleValue()-x,py.doubleValue()-y),pz.doubleValue()-z)<=radius;
                };
            }
            case "exists","compare","inventory" -> {
                Program.Value left;
                if (type.equals("inventory")) {
                    String id=f.string("item");
                    if (!items.contains(id)) throw f.bad("未知物品 "+id);
                    left=run->run.read("inventory:"+id);
                } else if (f.has("left")) left=Values.compile(f.take("left"),this,depth+1);
                else {
                    String key=f.string("key");
                    Template.validate(key);
                    left=run->run.read(key);
                }
                if (type.equals("exists")) yield run -> left.get(run)!=null;
                String op=f.or("op","eq");
                if (!Set.of("eq","ne","gt","ge","lt","le","contains","in","starts-with","ends-with",
                        "equals-ignore-case","between").contains(op)) throw f.bad("未知比较 "+op);
                var expected=Values.compile(f.take("value"),this,depth+1);
                yield run -> compare(left.get(run),op,expected.get(run));
            }
            default -> throw f.bad("未知条件 "+type);
        };
        f.done();
        return run -> run.evaluate(rule);
    }

    private static boolean between(double x,double a,double b) {
        return x>=Math.min(a,b) && x<=Math.max(a,b);
    }
    private static Boolean compare(Object actual,String op,Object expected) {
        if (actual==null || expected==null) return null;
        if (op.equals("in")) return compare(expected,"contains",actual);
        if (op.equals("between") && expected instanceof List<?> range && range.size()==2) {
            var lower=compare(actual,"ge",range.get(0));
            var upper=compare(actual,"le",range.get(1));
            return lower==null || upper==null?null:Boolean.valueOf(lower && upper);
        }
        if (op.equals("contains") && actual instanceof List<?> list)
            return list.stream().anyMatch(v->Boolean.TRUE.equals(compare(v,"eq",expected)));
        if (actual instanceof String s && expected instanceof String t) return switch(op) {
            case "contains" -> s.contains(t);
            case "starts-with" -> s.startsWith(t);
            case "ends-with" -> s.endsWith(t);
            case "equals-ignore-case" -> s.equalsIgnoreCase(t);
            case "eq" -> s.equals(t);
            case "ne" -> !s.equals(t);
            default -> null;
        };
        if (actual instanceof Number a && expected instanceof Number b) {
            int order=new BigDecimal(a.toString()).compareTo(new BigDecimal(b.toString()));
            return switch (op) {
                case "eq" -> order==0;
                case "ne" -> order!=0;
                case "gt" -> order>0;
                case "ge" -> order>=0;
                case "lt" -> order<0;
                case "le" -> order<=0;
                default -> null;
            };
        }
        if (actual.getClass()!=expected.getClass() && !(actual instanceof List<?> && expected instanceof List<?>)) return null;
        if (op.equals("eq")) return actual.equals(expected);
        if (op.equals("ne")) return !actual.equals(expected);
        return null;
    }
}
