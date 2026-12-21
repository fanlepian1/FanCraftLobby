package cn.fancraft.protocol;

import static cn.fancraft.protocol.Wire.*;
import java.net.URI;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.*;
import org.java_websocket.client.WebSocketClient;
import org.java_websocket.handshake.ServerHandshake;

/** One node, one authenticated connection. No retransmission of transfer requests. */
public final class Control implements AutoCloseable {
    private final ScheduledExecutorService worker=Executors.newSingleThreadScheduledExecutor(task -> {
        var thread=new Thread(task,"fcl-control");
        thread.setDaemon(true);
        return thread;
    });
    private final URI address;
    private final Map<String,String> headers;
    private final Supplier<Sample> sample;
    private final BooleanSupplier maintenance;
    private final Consumer<Update> listener;
    private final Runnable reset;
    private WebSocketClient active;
    private int failures;
    private long seq,last;
    private boolean stopped;

    public static URI endpoint(String value) {
        URI uri;
        try { uri=URI.create(value); }
        catch (IllegalArgumentException bad) { throw new IllegalArgumentException("控制地址格式无效"); }
        if (uri.getPort()==0 || uri.getPort()>65535 || value.length()>512 || uri.getRawPath().contains("%"))
            throw new IllegalArgumentException("控制地址端口或路径无效");
        if (uri.getHost()==null || uri.getUserInfo()!=null || uri.getQuery()!=null || uri.getFragment()!=null ||
            !("wss".equals(uri.getScheme()) || "ws".equals(uri.getScheme()) && "127.0.0.1".equals(uri.getHost())))
            throw new IllegalArgumentException("远程控制通道必须使用 WSS");
        return uri;
    }
    public Control(String role,Supplier<Sample> sample,BooleanSupplier maintenance,Consumer<Update> listener,Runnable reset) {
        address=endpoint(Objects.requireNonNull(System.getenv("FCL_CONTROL_URI"),"缺少 FCL_CONTROL_URI"));
        String token=System.getenv("FCL_NODE_TOKEN");
        if (token==null || !token.matches("[A-Za-z0-9_-]{32,128}")) throw new IllegalArgumentException("无效节点凭据");
        headers=Map.of("Fcl-Node",id(System.getenv("FCL_NODE_ID")),"Fcl-Role",role,
                "Fcl-Version","1","Authorization","Bearer "+token);
        this.sample=sample;
        this.maintenance=maintenance;
        this.listener=listener;
        this.reset=reset;
    }
    public void start() {
        worker.execute(this::connect);
        worker.scheduleWithFixedDelay(this::heartbeat,5,5,TimeUnit.SECONDS);
    }
    private synchronized void connect() {
        if (stopped) return;
        last=0;
        seq=0;
        active=new WebSocketClient(address,draft(),headers,4000) {
            @Override protected void onSetSSLParameters(javax.net.ssl.SSLParameters params) {
                super.onSetSSLParameters(params);
                params.setEndpointIdentificationAlgorithm("HTTPS");
            }
            @Override public void onOpen(ServerHandshake h) {
                synchronized (Control.this) { if (active==this) heartbeat(); }
            }
            @Override public void onMessage(String s) {
                synchronized (Control.this) {
                    if (active!=this) return;
                    try {
                        Update u=decode(s,Update.class);
                        if (u.seq()<=last || !fresh(u.time(),System.currentTimeMillis(),TTL)) throw new IllegalArgumentException();
                        last=u.seq();
                        failures=0;
                        listener.accept(u);
                    } catch (RuntimeException bad) { close(1008); }
                }
            }
            @Override public void onError(Exception e) { /* onClose schedules the retry */ }
            @Override public void onClose(int code,String reason,boolean remote) {
                synchronized (Control.this) {
                    if (stopped || active!=this) return;
                    active=null;
                    reset.run();
                    int delay=1<<Math.min(5,failures++);
                    System.getLogger("FCL").log(System.Logger.Level.WARNING,"控制链路中断，重连退避 "+delay+"s");
                    worker.schedule(Control.this::connect,delay*1000L+ThreadLocalRandom.current().nextInt(800),TimeUnit.MILLISECONDS);
                }
            }
        };
        active.setConnectionLostTimeout(15);
        active.connect();
    }
    private synchronized void heartbeat() {
        if (active==null || !active.isOpen()) return;
        try { active.send(encode(new Beat(++seq,System.currentTimeMillis(),maintenance.getAsBoolean(),sample.get()))); }
        catch (RuntimeException e) { active.close(); }
    }
    @Override public synchronized void close() {
        stopped=true;
        worker.shutdownNow();
        if (active!=null) active.close();
        active=null;
        reset.run();
    }
}
