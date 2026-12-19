package cn.fancraft.lobby.engine;

import cn.fancraft.lobby.api.StoredValue;
import java.util.*;
import java.util.function.BiConsumer;

/** 每个玩家会话独占，global 由同一大厅共享。所有写入由执行器串行提交。 */
public final class Variables {
    public record Key(String scope,String name) {
        public Key {
            if (!Set.of("local","session","player","global","menu").contains(scope))
                throw new IllegalArgumentException("只读或未知变量域 "+scope);
            StoredValue.key(name);
        }
        public static Key parse(String path) {
            var pieces=path.split("\\.",2);
            if (pieces.length!=2) throw new IllegalArgumentException("变量需要 scope.name");
            return new Key(pieces[0],pieces[1]);
        }
    }
    private final Map<String,StoredValue> global,player;
    private final Map<String,StoredValue> session=new HashMap<>();
    private Map<String,StoredValue> menu;
    private final BiConsumer<String,StoredValue> persist;

    public Variables(Map<String,StoredValue> global,Map<String,StoredValue> loaded,BiConsumer<String,StoredValue> persist) {
        this.global=global;
        player=new HashMap<>(loaded);
        this.persist=persist;
    }

    public void openMenu() { menu=new HashMap<>(); }
    public void closeMenu() { menu=null; }

    public final class Frame {
        private final Map<String,StoredValue> local=new HashMap<>();
        private final Map<String,StoredValue> originalMenu=menu;
        private Map<String,StoredValue> bucket(Key key) {
            return switch (key.scope()) {
                case "local" -> local;
                case "session" -> session;
                case "player" -> player;
                case "global" -> global;
                case "menu" -> originalMenu==menu?menu:null;
                default -> throw new IllegalArgumentException();
            };
        }
        public Object get(Key key,long now) {
            var map=bucket(key);
            var v=map==null?null:map.get(key.name());
            return v==null || v.expired(now)?null:v.value();
        }
        public void write(Key key,String operation,Object value,long ttl,long now) {
            var map=bucket(key);
            if (map==null) throw new IllegalStateException("菜单会话失效");
            map.values().removeIf(v -> v.expired(now));
            var prior=map.get(key.name());
            if (prior==null && map.size()>=128 && !operation.equals("delete"))
                throw new IllegalStateException("变量域已满");
            StoredValue update=switch (operation) {
                case "delete" -> null;
                case "set" -> new StoredValue(value,ttl==0?0:Math.addExact(now,ttl));
                case "add" -> {
                    var old=prior==null?null:prior.value();
                    Object next;
                    if (value instanceof Long delta && (old==null || old instanceof Long))
                        next=Math.addExact(old==null?0L:(long)old,delta);
                    else if (value instanceof Double delta && (old==null || old instanceof Double))
                        next=(old==null?0d:(double)old)+delta;
                    else throw new IllegalArgumentException("不能对不同类型自增");
                    yield new StoredValue(next,ttl>0?Math.addExact(now,ttl):prior==null?0:prior.expiresAt());
                }
                default -> throw new IllegalArgumentException("未知写入");
            };
            if (key.scope().equals("player")) persist.accept(key.name(),update);
            if (update==null) map.remove(key.name()); else map.put(key.name(),update);
        }
    }
}
