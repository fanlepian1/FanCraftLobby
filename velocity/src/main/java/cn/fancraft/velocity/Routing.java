package cn.fancraft.velocity;

import java.util.*;
import java.util.function.Predicate;
import static cn.fancraft.protocol.Wire.*;

final class Routing {
    enum Mode { LEAST, ORDERED, BALANCED }
    record Options(int weight,int limit,Set<Integer> protocols,String whitelist) {
        static final Options DEFAULT=new Options(1,0,Set.of(),"");
        Options {
            protocols=Set.copyOf(protocols);
            if (weight<1 || weight>100 || limit<0 || limit>100000 || protocols.size()>64 ||
                    protocols.stream().anyMatch(i->i<1 || i>100000))
                throw new IllegalArgumentException("路由参数越界");
        }
    }
    record Choice(Node node,Access access,int load,Integer capacity) {
        double score(Mode mode) {
            return switch (mode) {
                case ORDERED -> node.config.order();
                case LEAST -> load;
                case BALANCED -> (load+1.0)/((capacity==null?1:Math.max(1,capacity))*node.options.weight());
            };
        }
    }
    static Choice check(Node node,long now,int live,int pending,int protocol,Predicate<String> granted) {
        var cfg=node.config;
        var opts=node.options;
        var entry=node.view(now);
        int load=Math.max(live,Objects.requireNonNullElse(entry.online(),0))+pending;
        Access state=entry.access();
        if (node.role.equals("bridge") && !cfg.visible() ||
                !cfg.permission().isEmpty() && !granted.test(cfg.permission()) ||
                !cfg.groupPermission().isEmpty() && !granted.test(cfg.groupPermission())) state=Access.DENIED;
        else if (!opts.protocols().isEmpty() && !opts.protocols().contains(protocol)) state=Access.VERSION;
        else if (state==Access.WHITELIST && !opts.whitelist().isEmpty() && granted.test(opts.whitelist())) state=Access.READY;
        if (state==Access.READY && entry.max()!=null && load>=entry.max()) state=Access.FULL;
        return new Choice(node,state,load,entry.max());
    }
    static Optional<Choice> choose(List<Choice> choices,Mode mode) {
        // Never report a restricted node's state when another member can be described.
        return choices.stream().min(Comparator.comparingInt((Choice c)->switch(c.access()) {
                    case READY -> 0;
                    case DENIED -> 2;
                    default -> 1;
                }).thenComparingDouble(c->c.score(mode))
                .thenComparingInt(c->c.node().config.order()).thenComparing(c->c.node().config.id()));
    }
}
