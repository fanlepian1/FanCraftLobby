package cn.fancraft.lobby.engine;

import java.time.*;
import java.util.*;

/** Compiled chat audiences and localized notices. Untrusted text is never parsed as MiniMessage. */
public record MessagePlan(String locale,ZoneId zone,Map<String,Notice> notices,List<String> rotation,
                          boolean random,long interval,List<Schedule> schedule) {
    public record Channel(String id,String permission,int radius,Template format) {}
    public record Style(Program.Rule condition,Template format) {}
    public record Social(Map<String,Channel> channels,List<Style> styles,List<String> blocked,int burst,long window,
                         boolean direct,Map<String,Map<String,Template>> feedback) {}
    public record Notice(String id,String type,Map<String,Template> text,int priority,long duration,
                         boolean important,Program.Rule condition,String action,String sound) {}
    public record Schedule(String id,LocalTime time,LocalDate date,DayOfWeek day) {
        public boolean matches(ZonedDateTime now) {
            return now.toLocalTime().withSecond(0).withNano(0).equals(time)
                    && (date==null || now.toLocalDate().equals(date)) && (day==null || day==now.getDayOfWeek());
        }
    }
    public static String normalize(String input) {
        return java.text.Normalizer.normalize(input,java.text.Normalizer.Form.NFKC)
                .toLowerCase(Locale.ROOT).replaceAll("[\\p{Z}\\p{C}\\s]+","");
    }
    private static String id(String name) {
        if (!name.matches("[a-z][a-z0-9_-]{0,31}")) throw new IllegalArgumentException("消息或频道 ID 无效 "+name);
        return name;
    }
    private static int number(Fields f,String key,int low,int high,int fallback) {
        if (!f.has(key)) return fallback;
        if (f.take(key) instanceof Integer n && n>=low && n<=high) return n;
        throw f.bad(key+" 范围 "+low+"～"+high);
    }
    private static long period(Fields f,String key,long fallback,long min,long max) {
        if (!f.has(key)) return fallback;
        long value=f.millis(key);
        if (value<min || value>max) throw f.bad(key+" 超出范围");
        return value;
    }
    private static Template format(Fields f) {
        var value=f.string("format");
        if (!value.contains("%chat_message%")) throw f.bad("缺少 %chat_message%");
        return new Template(value);
    }
    private static String language(String code) {
        if (!code.matches("[a-z]{2,3}(_[a-z]{2,4})?")) throw new IllegalArgumentException("语言代码无效 "+code);
        return code;
    }
    private static Map<String,Template> translations(Fields f) {
        var map=new HashMap<String,Template>();
        map.put("",new Template(f.string("text")));
        if (f.has("translations")) {
            var data=new Fields(f.take("translations"),"translations");
            if (data.all().size()>16) throw f.bad("最多 16 种翻译");
            for (String key:data.all().keySet()) map.put(language(key),new Template(data.string(key)));
        }
        return Map.copyOf(map);
    }
    public static Template localize(Map<String,Template> map,String code,String fallback) {
        var match=map.get(code);
        if (match==null) match=map.get(code.split("_",2)[0]);
        return match!=null?match:map.getOrDefault(fallback,map.get(""));
    }
    static Social social(Fields c,Conditions conditions) {
        var channels=new LinkedHashMap<String,Channel>();
        channels.put("local",new Channel("local",null,0,null));
        if (c.has("channels")) for (Object raw:c.list("channels")) {
            var f=new Fields(raw,"chat/channels");
            String key=id(f.string("id"));
            var entry=new Channel(key,f.has("permission")?f.node():null,number(f,"radius",0,512,0),
                    f.has("format")?format(f):null);
            if (channels.size()>=16 || channels.putIfAbsent(key,entry)!=null || key.equals("global") && entry.radius()>0)
                throw f.bad("频道重复、过多或跨服频道指定了半径");
            if (key.equals("global") && entry.format()!=null &&
                    !Set.of("player_name","player_uuid","chat_message","chat_channel","chat_server").containsAll(entry.format().dependencies()))
                throw f.bad("跨服频道只能使用发件人身份、来源与正文");
            f.done();
        }
        var styles=new ArrayList<Style>();
        if (c.has("styles")) for (Object raw:c.list("styles")) {
            var f=new Fields(raw,"chat/styles");
            styles.add(new Style(conditions.compile(f.take("condition"),0),format(f)));
            if (styles.size()>32) throw f.bad("最多 32 组聊天格式");
            f.done();
        }
        var blocked=new LinkedHashSet<String>();
        if (c.has("blocked-words")) for (Object raw:c.list("blocked-words")) {
            if (!(raw instanceof String word) || word.length()>64 || normalize(word).isEmpty()) throw c.bad("无效过滤词");
            blocked.add(normalize(word));
        }
        var feedback=new HashMap<String,Map<String,Template>>();
        if (c.has("feedback")) {
            var data=new Fields(c.take("feedback"),"chat/feedback");
            for (String key:data.all().keySet()) {
                if (!Set.of("denied","limited","filtered","unavailable","sent","received","mention").contains(key))
                    throw c.bad("未知聊天提示 "+key);
                var field=new Fields(data.take(key),key);
                feedback.put(key,translations(field));
                field.done();
            }
        }
        return new Social(Collections.unmodifiableMap(channels),List.copyOf(styles),List.copyOf(blocked),
                number(c,"burst",1,40,5),period(c,"window",5000,1000,60000),
                !c.has("direct") || c.flag("direct"),Map.copyOf(feedback));
    }
    static MessagePlan read(Fields f,Conditions conditions,Program program) {
        String locale=language(f.or("locale","zh_cn"));
        var zone=ZoneId.of(f.or("timezone","Asia/Shanghai"));
        var notices=new LinkedHashMap<String,Notice>();
        if (f.has("messages")) for (Object raw:f.list("messages")) {
            var n=new Fields(raw,"announcement/messages");
            String key=id(n.string("id")),type=n.or("type","chat"),action=n.or("action",null);
            if (!Set.of("chat","actionbar","title","bossbar").contains(type) || notices.containsKey(key))
                throw n.bad("消息类型无效或 ID 重复 "+key);
            if (action!=null && !program.groups().containsKey(action)) throw n.bad("未知公告动作 "+action);
            var notice=new Notice(key,type,translations(n),number(n,"priority",0,100,10),
                    period(n,"duration",3000,500,60000),n.flag("important"),
                    n.has("condition")?conditions.compile(n.take("condition"),0):null,action,n.or("sound",null));
            n.done();
            notices.put(key,notice);
        }
        for (String key:program.noticeTargets()) {
            var message=notices.get(key);
            if (message==null || message.action()!=null) throw f.bad("动作只能引用存在且未挂接动作的消息 "+key);
        }
        var rotation=new ArrayList<String>();
        if (f.has("rotation")) for (Object key:f.list("rotation")) {
            if (!(key instanceof String name) || !notices.containsKey(name) || rotation.contains(name))
                throw f.bad("未知或重复的轮播消息 "+key);
            rotation.add(name);
        }
        var schedule=new ArrayList<Schedule>();
        if (f.has("schedule")) for (Object raw:f.list("schedule")) {
            var s=new Fields(raw,"announcement/schedule");
            String key=s.string("message"),time=s.string("at");
            if (!notices.containsKey(key) || !time.matches("[0-2][0-9]:[0-5][0-9]")) throw s.bad("无效定时消息");
            try {
                schedule.add(new Schedule(key,LocalTime.parse(time),s.has("date")?LocalDate.parse(s.string("date")):null,
                        s.has("day")?DayOfWeek.valueOf(s.string("day").toUpperCase(Locale.ROOT)):null));
            } catch (RuntimeException ex) { throw s.bad("日期、时间或星期无效"); }
            s.done();
        }
        var result=new MessagePlan(locale,zone,Collections.unmodifiableMap(notices),List.copyOf(rotation),
                f.flag("random"),period(f,"interval",60000,1000,86400000),List.copyOf(schedule));
        f.done();
        return result;
    }
}
