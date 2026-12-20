import cn.fancraft.protocol.Wire;
import java.net.InetSocketAddress;
import org.java_websocket.WebSocket;
import org.java_websocket.handshake.ClientHandshake;
import org.java_websocket.server.WebSocketServer;

public final class Receiver extends WebSocketServer {
    Receiver() { super(new InetSocketAddress("127.0.0.1",0),2); }
    public void onStart() { System.out.println("READY "+getPort()); }
    public void onOpen(WebSocket socket,ClientHandshake request) {
        if (!request.getFieldValue("Authorization").equals("Bearer "+System.getenv("FCL_NODE_TOKEN"))
                || !request.getFieldValue("Fcl-Role").equals("bridge") ||
                !request.getFieldValue("Fcl-Version").equals("1")) {
            socket.close(1008);
            return;
        }
        socket.setAttachment(Wire.id(request.getFieldValue("Fcl-Node")));
    }
    public void onMessage(WebSocket socket,String message) {
        var beat=Wire.decode(message,Wire.Beat.class);
        if (socket.getAttachment()!=null && beat.metrics()!=null && Wire.fresh(beat.time(),System.currentTimeMillis(),Wire.TTL))
            System.out.println("BEAT "+socket.getAttachment()+" "+Wire.encode(beat));
    }
    public void onError(WebSocket socket,Exception ex) { ex.printStackTrace(); }
    public void onClose(WebSocket socket,int code,String reason,boolean remote) {}
    public static void main(String[] args) throws Exception {
        var server=new Receiver();
        server.start();
        System.in.read();
        server.stop(2000);
    }
}
