package cn.fancraft.lobby.engine;

import cn.fancraft.lobby.api.StoredValue;
import java.math.*;
import java.util.*;
import static cn.fancraft.lobby.engine.Program.Value;

/** Typed operands. A string is always literal, never a second template or executable code. */
final class Values {
    private Values() {}
    static Value compile(Object raw,Conditions conditions,int depth) {
        if (depth>16) throw new IllegalArgumentException("表达式嵌套超过 16 层");
        if (!(raw instanceof Map<?,?>)) {
            Object literal=new StoredValue(raw,0).value();
            return run->literal;
        }
        var f=new Fields(raw,"value");
        Value result;
        if (f.has("ttl")) {
            var key=Variables.Key.parse(f.string("ttl"));
            result=run->run.ttl(key);
        } else if (f.has("read")) {
            String name=f.string("read");
            Template.validate(name);
            result=run->run.read(name);
        } else if (f.has("if")) {
            var guard=conditions.compile(f.take("if"),depth+1);
            var yes=compile(f.take("then"),conditions,depth+1);
            var no=compile(f.take("else"),conditions,depth+1);
            result=run->{
                Boolean match=guard.test(run);
                return match==null?null:(match?yes:no).get(run);
            };
        } else {
            String op=f.string("op");
            var args=f.list("args").stream().map(a->compile(a,conditions,depth+1)).toList();
            int size=switch(op) {
                case "upper","lower","length","trim","round","floor","ceil","number","text","not" -> 1;
                case "add","subtract","multiply","divide","mod","percent","min","max","at","join" -> 2;
                case "substring","replace","clamp" -> 3;
                case "concat","coalesce" -> args.size();
                default -> throw f.bad("未知运算 "+op);
            };
            if (args.size()!=size || size>16) throw f.bad("参数数量不符 "+op);
            result=run->{
                var values=new ArrayList<Object>(size);
                for (var arg:args) {
                    Object value=arg.get(run);
                    if (op.equals("coalesce")) {
                        if (value!=null) return value;
                    } else if (value==null) return null;
                    values.add(value);
                }
                if (op.equals("coalesce")) return null;
                return apply(op,values);
            };
        }
        f.done();
        return run->{
            if (!run.spend()) return null;
            try {
                Object value=result.get(run);
                return value==null?null:new StoredValue(value,0).value();
            } catch (ArithmeticException | IllegalArgumentException | IndexOutOfBoundsException ex) {
                return null;
            }
        };
    }
    private static String string(Object value) {
        if (value instanceof String s) return s;
        throw new IllegalArgumentException("需要文本");
    }
    private static BigDecimal decimal(Object value) {
        if (!(value instanceof Number)) throw new IllegalArgumentException("需要数值");
        return new BigDecimal(value.toString());
    }
    private static Object number(BigDecimal n,boolean integral) {
        if (integral) return n.longValueExact();
        return n.doubleValue();
    }
    private static Object apply(String op,List<Object> args) {
        Object a=args.getFirst();
        return switch (op) {
            case "upper" -> string(a).toUpperCase(Locale.ROOT);
            case "lower" -> string(a).toLowerCase(Locale.ROOT);
            case "trim" -> string(a).strip();
            case "length" -> a instanceof List<?> l?l.size():string(a).codePointCount(0,string(a).length());
            case "text" -> a.toString();
            case "number" -> {
                String s=string(a);
                if (!s.matches("-?[0-9]{1,19}(\\.[0-9]{1,16})?")) yield null;
                yield number(new BigDecimal(s),!s.contains("."));
            }
            case "not" -> a instanceof Boolean b?!b:null;
            case "concat" -> String.join("",args.stream().map(Object::toString).toList());
            case "join" -> a instanceof List<?> l?String.join(string(args.get(1)),l.stream().map(Object::toString).toList()):null;
            case "at" -> a instanceof List<?> l?l.get(decimal(args.get(1)).intValueExact()):null;
            case "replace" -> {
                String input=string(a),from=string(args.get(1)),to=string(args.get(2));
                if (from.isEmpty()) yield null;
                yield input.replace(from,to);
            }
            case "substring" -> {
                String s=string(a);
                int start=decimal(args.get(1)).intValueExact(),end=decimal(args.get(2)).intValueExact();
                yield s.substring(s.offsetByCodePoints(0,start),s.offsetByCodePoints(0,end));
            }
            case "floor","round","ceil" -> decimal(a).setScale(0,switch (op) {
                case "floor" -> RoundingMode.FLOOR;
                case "ceil" -> RoundingMode.CEILING;
                default -> RoundingMode.HALF_UP;
            }).longValueExact();
            default -> {
                var x=decimal(a);
                var y=decimal(args.get(1));
                var value=switch (op) {
                    case "add" -> x.add(y);
                    case "subtract" -> x.subtract(y);
                    case "multiply" -> x.multiply(y);
                    case "divide" -> x.divide(y,MathContext.DECIMAL64);
                    case "percent" -> x.movePointRight(2).divide(y,MathContext.DECIMAL64);
                    case "mod" -> x.remainder(y);
                    case "min" -> x.min(y);
                    case "max" -> x.max(y);
                    case "clamp" -> {
                        var high=decimal(args.get(2));
                        if (y.compareTo(high)>0) throw new IllegalArgumentException("区间倒置");
                        yield x.max(y).min(high);
                    }
                    default -> throw new IllegalArgumentException(op);
                };
                yield number(value,!op.equals("divide") && !op.equals("percent") &&
                        args.stream().allMatch(Long.class::isInstance));
            }
        };
    }
}
