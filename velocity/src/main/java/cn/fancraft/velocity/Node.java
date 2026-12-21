package cn.fancraft.velocity;

import java.util.*;
import static cn.fancraft.protocol.Wire.*;

final class Node {
    enum Policy { AUTO, REQUIRED, DISABLED }
    record Config(String id,String name,String group,String icon,String description,int order,boolean visible,
                  String permission,String groupPermission,Policy policy,boolean maintenance) {}
    record Ping(int online,int max,String version,String motd,long latency) {}
    final Config config;
    final Routing.Options options;
    final String role;
    final String token;
    private Reach reach=Reach.UNKNOWN;
    private long pingAt;
    private int good,bad;
    private Ping basic;
    private Beat beat;
    private Link link=Link.MISSING;

    Node(Config config,String role,String token) {
        this(config,role,token,Routing.Options.DEFAULT);
    }
    Node(Config config,String role,String token,Routing.Options options) {
        this.options=options;
        this.config=config;
        this.role=role;
        this.token=token;
    }
    synchronized void inherit(Node old) {
        synchronized(old) {
            reach=old.reach; pingAt=old.pingAt; good=old.good; bad=old.bad; basic=old.basic;
            if (canKeep(old)) { beat=old.beat; link=old.link; }
        }
    }
    boolean canKeep(Node old) { return role.equals(old.role) && token!=null && token.equals(old.token); }
    synchronized void ping(Ping ping,long now) {
        if (ping==null) {
            good=0;
            if (++bad>=2) { reach=Reach.OFFLINE; basic=null; }
        } else {
            if (now-pingAt>TTL) { good=0; reach=Reach.UNKNOWN; }
            bad=0;
            basic=ping;
            pingAt=now;
            if (++good>=2) reach=Reach.ONLINE;
        }
    }
    synchronized void disconnect(Link reason) {
        beat=null;
        link=reason;
        // A new lobby process must earn readiness with its own ping samples.
        if (role.equals("lobby")) { good=0; bad=0; reach=Reach.UNKNOWN; basic=null; }
    }
    synchronized void report(Beat next) { beat=next; link=Link.AUTHENTICATED; }
    synchronized Entry view(long now) {
        var policy=config.policy();
        boolean disabled=policy==Policy.DISABLED;
        boolean expired=beat!=null && (!fresh(beat.time(),now,TTL) || role.equals("bridge") && beat.metrics()==null);
        Link state=disabled?Link.DISABLED:expired?Link.EXPIRED:link;
        Beat data=state==Link.AUTHENTICATED?beat:null;
        Sample metrics=data==null?null:data.metrics();
        Reach status=reach==Reach.ONLINE && !fresh(pingAt,now,TTL)?Reach.UNKNOWN:reach;
        Ping ping=status==Reach.ONLINE?basic:null;
        Integer online=ping==null || ping.online()<0?null:ping.online();
        Integer max=ping==null || ping.max()<0?null:ping.max();
        if (ping!=null && metrics!=null) {
            if (metrics.players()!=null) online=metrics.players();
            if (metrics.capacity()!=null) max=metrics.capacity();
        }
        if (ping!=null && options.limit()>0) max=max==null?options.limit():Math.min(max,options.limit());
        Access access;
        if (config.maintenance() || data!=null && data.maintenance()) access=Access.MAINTENANCE;
        else if (status==Reach.OFFLINE) access=Access.OFFLINE;
        else if (ping==null) access=Access.PENDING;
        else if (policy==Policy.REQUIRED && data==null) access=Access.REQUIRED;
        else if (metrics!=null && metrics.whitelist()) access=Access.WHITELIST;
        else if (max!=null && online!=null && online>=max) access=Access.FULL;
        else access=Access.READY;
        return new Entry(config.id(),config.name(),config.group(),config.icon(),config.description(),status,state,
                access,online,max,
                ping==null?null:ping.version(),ping==null?null:ping.motd(),ping==null?null:ping.latency(),
                pingAt,data==null?0:data.time(),metrics);
    }
}
