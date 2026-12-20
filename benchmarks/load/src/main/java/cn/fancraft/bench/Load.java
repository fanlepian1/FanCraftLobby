package cn.fancraft.bench;

import net.minestom.server.MinecraftServer;
import net.minestom.server.coordinate.Pos;
import net.minestom.server.entity.*;
import net.minestom.server.item.ItemStack;
import net.minestom.server.network.*;
import net.minestom.server.network.packet.*;
import net.minestom.server.network.packet.client.ClientPacket;
import net.minestom.server.network.packet.client.common.ClientKeepAlivePacket;
import net.minestom.server.network.packet.client.configuration.*;
import net.minestom.server.network.packet.client.handshake.ClientHandshakePacket;
import net.minestom.server.network.packet.client.login.*;
import net.minestom.server.network.packet.client.play.*;
import net.minestom.server.network.packet.server.common.*;
import net.minestom.server.network.packet.server.configuration.*;
import net.minestom.server.network.packet.server.login.*;
import net.minestom.server.network.packet.server.play.*;
import java.io.*;
import java.net.Socket;
import java.util.*;
import java.util.concurrent.atomic.*;
import java.util.zip.Inflater;

/** 独立进程，固定回环地址，最多 50 条游戏连接。只解码驱动交互所需的字段。 */
public final class Load {
    private static final AtomicInteger ready = new AtomicInteger(), failures = new AtomicInteger();
    private static final LongAdder rx = new LongAdder(), tx = new LongAdder(), chunks = new LongAdder();
    private static volatile boolean spread,acceptance;
    private static volatile boolean hub,manual,network,display,features;
    private final Set<Integer> visible=java.util.concurrent.ConcurrentHashMap.newKeySet();
    private final int index;
    private final Socket socket;
    private final NetworkBuffer output = NetworkBuffer.resizableBuffer(1024);
    private final byte[] outgoing = new byte[2048];
    private volatile ConnectionState state = ConnectionState.HANDSHAKE;
    private volatile int threshold, hologram = -1, guide = -1, window, revision;
    private volatile boolean playing, closed;
    private volatile Pos spawn;
    private final Map<Integer,Pos> guides=new HashMap<>();
    private int pending;

    Load(int index,int port) throws IOException {
        this.index=index;
        socket=new Socket("127.0.0.1",port);
        socket.setTcpNoDelay(true);
        socket.setSoTimeout(30000);
        Thread.startVirtualThread(this::read);
    }

    // The bundled FixedBitSet writer calls toByteArray(), which normally strips all trailing zeros.
    // Protocol 774 still requires exactly three bytes for an empty 20-bit acknowledgement field.
    private static final class EmptyAcknowledgements extends BitSet {
        private static final long serialVersionUID=1L;
        @Override public byte[] toByteArray() { return new byte[3]; }
    }

    private synchronized void send(ClientPacket packet) throws IOException {
        output.clear();
        PacketWriting.writeFramedPacket(output,state,packet,threshold);
        int n=(int)output.writeIndex();
        output.copyTo(0,outgoing,0,n);
        state=PacketVanilla.nextClientState(packet,state);
        socket.getOutputStream().write(outgoing,0,n);
        tx.add(n);
    }

    private static int varInt(InputStream stream) throws IOException {
        int value=0;
        for (int shift=0;shift<35;shift+=7) {
            int b=stream.read();
            if (b<0) throw new EOFException();
            value|=(b&127)<<shift;
            if (b<128) return value;
        }
        throw new IOException("Invalid frame");
    }

    private void read() {
        var inflater = new Inflater();
        try {
            String name="FclProbe"+index;
            send(new ClientHandshakePacket(MinecraftServer.PROTOCOL_VERSION,"localhost",socket.getPort(),
                    ClientHandshakePacket.Intent.LOGIN));
            send(new ClientLoginStartPacket(name, UUID.nameUUIDFromBytes(name.getBytes())));
            var in=new DataInputStream(new BufferedInputStream(socket.getInputStream(),32768));
            byte[] raw=new byte[65536], plain=new byte[65536];
            while(!closed) {
                int size=varInt(in);
                if(size<1 || size>4_194_304) throw new IOException("frame size");
                if(size>raw.length) raw=new byte[size];
                in.readFully(raw,0,size);
                rx.add(size);
                var data=new DataInputStream(new ByteArrayInputStream(raw,0,size));
                int length=threshold==0?0:varInt(data);
                if(length!=0) {
                    if(length<1 || length>8_388_608) throw new IOException("inflate size");
                    if(length>plain.length) plain=new byte[length];
                    inflater.reset();
                    inflater.setInput(raw,size-data.available(),data.available());
                    if(inflater.inflate(plain)!=length) throw new IOException("short inflation");
                    data=new DataInputStream(new ByteArrayInputStream(plain,0,length));
                }
                var type=PacketVanilla.SERVER_PACKET_PARSER.stateRegistry(state).packetInfo(varInt(data)).packetClass();
                if(network && index==0 && state==ConnectionState.CONFIGURATION && !type.getSimpleName().equals("RegistryDataPacket"))
                    System.out.println("CONFIG "+type.getSimpleName());
                if(display && state==ConnectionState.PLAY) {
                    data.mark(Integer.MAX_VALUE);
                    var text=new String(data.readAllBytes(),java.nio.charset.StandardCharsets.ISO_8859_1);
                    data.reset();
                    var match=java.util.regex.Pattern.compile("(VIEW_[A-Z]+_).{0,96}?(FclProbe[0-9]+|member|test)",java.util.regex.Pattern.DOTALL).matcher(text);
                    while(match.find()) System.out.println("DISPLAY "+index+" "+type.getSimpleName()+" "+match.group(1)+match.group(2));
                }
                if(features && index==0 && (type==EntityAnimationPacket.class || type==EntityEquipmentPacket.class ||
                        type==TeamsPacket.class || type==EntityHeadLookPacket.class || type==EntityRotationPacket.class ||
                        type==ParticlePacket.class || type==ScoreboardObjectivePacket.class ||
                        type==PlayerListHeaderAndFooterPacket.class || type==SetPassengersPacket.class ||
                        type==SystemChatPacket.class || type==TimeUpdatePacket.class || type==ChangeGameStatePacket.class))
                    System.out.println("PACKET "+type.getSimpleName());
                if(features && index==0) {
                    if(type==OpenSignEditorPacket.class) {
                        signPosition=data.readLong();
                        System.out.println("FORM sign");
                    } else if(type==SetPlayerInventorySlotPacket.class) System.out.println("FORM slot "+varInt(data));
                    else if(type.getSimpleName().equals("ShowDialogPacket") || type==SystemChatPacket.class) {
                        String payload=new String(data.readAllBytes(),java.nio.charset.StandardCharsets.ISO_8859_1);
                        var match=java.util.regex.Pattern.compile("fcl:form/[a-f0-9-]{36}").matcher(payload);
                        if(match.find()) { formKey=match.group(); System.out.println("FORM dialog"); }
                        if(payload.contains("SUBMIT_")) System.out.println("ANSWER "+payload.substring(payload.indexOf("SUBMIT_")).replaceAll("[^a-zA-Z0-9_]",""));
                    }
                }
                receive(type,data);
            }
        } catch (Exception ex) {
            if(!closed && failures.incrementAndGet()<=3) ex.printStackTrace();
        } finally {
            inflater.end();
            if(playing) ready.decrementAndGet();
            close();
        }
    }

    private volatile String formKey;
    private volatile long signPosition;
    private void receive(Class<?> type,DataInputStream data) throws IOException {
        if(type==SetCompressionPacket.class) threshold=varInt(data);
        else if(type==LoginSuccessPacket.class) {
            send(new ClientLoginAcknowledgedPacket());
            if(network) send(new net.minestom.server.network.packet.client.common.ClientSettingsPacket(
                    net.minestom.server.network.player.ClientSettings.DEFAULT));
        }
        else if(type==PingPacket.class) send(new net.minestom.server.network.packet.client.common.ClientPongPacket(data.readInt()));
        else if(type==SelectKnownPacksPacket.class)
            send(new ClientSelectKnownPacksPacket(List.of(SelectKnownPacksPacket.MINECRAFT_CORE)));
        else if(type==StartConfigurationPacket.class) {
            window=pending=0;
            send(new ClientConfigurationAckPacket());
        }
        else if(type==FinishConfigurationPacket.class) send(new ClientFinishConfigurationPacket());
        else if(type==KeepAlivePacket.class) send(new ClientKeepAlivePacket(data.readLong()));
        else if(type==ChunkBatchFinishedPacket.class) send(new ClientChunkBatchReceivedPacket(12f));
        else if(type==ChunkDataPacket.class) chunks.increment();
        else if(type==PlayerPositionAndLookPacket.class) {
            int tid=varInt(data);
            Pos pos=new Pos(data.readDouble(),data.readDouble(),data.readDouble());
            send(new ClientTeleportConfirmPacket(tid));
            if(!playing) {
                spawn=pos;
                guides.forEach((id,at)->{ if(at.distance(pos)<(hub?4:.5)) guide=id; });
                if(index==0) System.out.println("spawn "+spawn+" guide "+guide);
                send(new ClientPlayerLoadedPacket());
                playing=true;
                ready.incrementAndGet();
                if(!network) Thread.startVirtualThread(this::play);
            } else if(hub && index==0) System.out.println("TELEPORT "+pos.x()+","+pos.y()+","+pos.z());
        } else if(type==SpawnEntityPacket.class) {
            int id=varInt(data);
            data.skipNBytes(16);
            int entityType=varInt(data);
            if(hub && index==0 && entityType==EntityType.PLAYER.id()) visible.add(id);
            if(display && entityType==EntityType.INTERACTION.id()) hologram=id;
            if(entityType==EntityType.MANNEQUIN.id()) {
                Pos at=new Pos(data.readDouble(),data.readDouble(),data.readDouble());
                guides.put(id,at);
                if(spawn!=null && at.distance(spawn)<(hub?4:.5)) guide=id;
            }
        } else if(hub && index==0 && type==DestroyEntitiesPacket.class) {
            for(int n=varInt(data);n>0;n--) visible.remove(varInt(data));
        } else if(type==OpenWindowPacket.class) pending=varInt(data);
        else if(type==WindowItemsPacket.class) {
            int id=varInt(data);
            if(id==pending && id!=0) {
                revision=varInt(data);
                window=id;
                if(manual && index==0) System.out.println("WINDOW "+id+" "+revision+" "+varInt(data));
            }
        } else if(type==CloseWindowPacket.class) window=0;
        else if(type==LoginDisconnectPacket.class || type==DisconnectPacket.class)
            throw new IOException("Server disconnect in "+state);
    }

    private void play() {
        try {
            double radius=2.2;

            double angle=index;
            for(int t=index*17;!closed;t++) {
                angle+=.165/radius;
                int jump=t%60;
                double dy=jump<12?1.24*Math.sin(Math.PI*jump/12):0;
                double target=spread?18+index%4*8:2.2;
                radius+=Math.clamp(target-radius,-.23,.23);
                Pos p=spawn.add(radius*Math.sin(angle),dy,radius*Math.cos(angle))
                        .withView((float)(180-Math.toDegrees(angle)),0);
                send(new ClientPlayerPositionAndRotationPacket(p,dy==0,false));
                if(hub) {
                    if(!manual && radius<3) {
                        int phase=t%80;
                        if(phase==0 && window==0) {
                            if(index%2==0 && guide>=0)
                                send(new ClientInteractEntityPacket(guide,
                                    new ClientInteractEntityPacket.InteractAt(0,1,0,PlayerHand.MAIN),false));
                            else send(new ClientUseItemPacket(PlayerHand.MAIN,t,0,0));
                        }
                        if(phase==8 && window!=0) click(11,revision,ClientClickWindowPacket.ClickType.PICKUP);
                        if(phase==15 && window!=0 && !network) click(2,revision,ClientClickWindowPacket.ClickType.PICKUP);
                        if(phase==22 && window!=0) click(acceptance?4:0,revision,ClientClickWindowPacket.ClickType.PICKUP);
                        if(acceptance && phase==29 && window!=0) click(5,revision,ClientClickWindowPacket.ClickType.PICKUP);
                        if(acceptance && phase==36 && window!=0) click(0,revision,ClientClickWindowPacket.ClickType.PICKUP);
                        if(phase==(acceptance?44:30)) closeWindow();
                    }
                    Thread.sleep(50);
                    continue;
                }
                if(t%160==0 && guide>=0 && radius<3 && window==0)
                    send(new ClientInteractEntityPacket(guide,
                            new ClientInteractEntityPacket.InteractAt(0,1,0,PlayerHand.MAIN),false));
                // 每轮逐页翻到目标页，覆盖所有五个容器。
                int end=(2+(t/160+index)%4)*6;
                if(t%160>0 && t%160<=end && t%160%6==0) {
                    int id=window;
                    if(id!=0) {
                        short slot=(short)(t%160<end ? 53 : 10+index%30);
                        send(new ClientClickWindowPacket(id,revision,slot,(byte)0,
                                ClientClickWindowPacket.ClickType.PICKUP,Map.of(),ItemStack.Hash.AIR));

                    }
                }
                if(t%160==end+5 && window!=0) {
                    send(new ClientCloseWindowPacket(window));
                    window=0;
                }
                Thread.sleep(50);
            }
        } catch(Exception ex) {
            if(!closed && failures.incrementAndGet()<=3) ex.printStackTrace();
            close();
        }
    }

    private void click(int slot,int state,ClientClickWindowPacket.ClickType type) throws IOException {
        send(new ClientClickWindowPacket(window,state,(short)slot,(byte)0,type,Map.of(),ItemStack.Hash.AIR));
    }
    private void closeWindow() throws IOException {
        if(window!=0) send(new ClientCloseWindowPacket(window));
        pending=0;
        window=0;
    }
    private void hubInput(String line) throws IOException,InterruptedException {
        if (line.startsWith("gui ")) {
            var a=line.split(" ");
            switch (a[1]) {
                case "name" -> send(new ClientNameItemPacket(a[2]));
                case "dialog" -> send(new net.minestom.server.network.packet.client.common.ClientCustomClickActionPacket(
                        net.kyori.adventure.key.Key.key(formKey),net.kyori.adventure.nbt.CompoundBinaryTag.builder().putString("answer",a[2]).build()));
                case "sign" -> send(new ClientUpdateSignPacket(new Pos(signPosition>>38,signPosition<<52>>52,signPosition<<26>>38),
                        true,List.of(a[2],"","","")));
                case "book" -> send(new ClientEditBookPacket(0,List.of(a[2]),null));
                case "close" -> closeWindow();
                default -> send(new ClientClickWindowPacket(window,a.length>4?Integer.parseInt(a[4]):revision,
                        Short.parseShort(a[2]),Byte.parseByte(a[3]),ClientClickWindowPacket.ClickType.valueOf(a[1]),Map.of(),ItemStack.Hash.AIR));
            }
            return;
        }
        switch(line) {
            case "pause" -> { manual=true; Thread.sleep(200); }
            case "visible" -> System.out.println("VISIBLE "+visible.size());
            case "stale" -> click(15,revision-1,ClientClickWindowPacket.ClickType.PICKUP);
            case "drag" -> click(15,revision,ClientClickWindowPacket.ClickType.QUICK_CRAFT);
            case "swap" -> click(15,revision,ClientClickWindowPacket.ClickType.SWAP);
            case "servers" -> click(11,revision,ClientClickWindowPacket.ClickType.PICKUP);
            case "last","paper","fabric" -> click(line.equals("last")?1:line.equals("paper")?2:3,revision,ClientClickWindowPacket.ClickType.PICKUP);
            case "retry" -> send(new ClientCommandChatPacket("fclretry"));
            case "back" -> click(0,revision,ClientClickWindowPacket.ClickType.PICKUP);
            case "home" -> click(15,revision,ClientClickWindowPacket.ClickType.PICKUP);
            case "hide","show","spawn","menu" -> send(new ClientCommandChatPacket(line));
            case "toggle" -> click(13,revision,ClientClickWindowPacket.ClickType.PICKUP);
            case "outside" -> send(new ClientPlayerPositionAndRotationPacket(spawn.add(60,0,0),true,false));
            case "void" -> send(new ClientPlayerPositionAndRotationPacket(spawn.add(0,-40,0),false,false));
            case "guide","hologram" -> send(new ClientInteractEntityPacket(line.equals("guide")?guide:hologram,
                    new ClientInteractEntityPacket.InteractAt(0,1,0,PlayerHand.MAIN),false));
            default -> throw new IllegalArgumentException(line);
        }
    }

    private void close() {
        closed=true;
        try { socket.close(); } catch(IOException ignored) {}
    }

    public static void main(String[] args) throws Exception {
        MinecraftServer.init();
        int port=Integer.parseInt(args[0]);
        display=args.length>1 && args[1].equals("--display");
        features=display || args.length>1 && args[1].equals("--features");
        network=features || args.length>1 && args[1].equals("--network");
        manual=network;
        acceptance=args.length>1 && args[1].equals("--acceptance");
        hub=acceptance || network || args.length>1 && args[1].equals("--hub");
        List<Load> bots = new ArrayList<>();
        Thread.startVirtualThread(()->{
            while(true) {
                System.out.printf("CLIENT %d,%d,%d,%d,%d%n",ready.get(),failures.get(),rx.sum(),tx.sum(),chunks.sum());
                try {Thread.sleep(1000);} catch(InterruptedException e) {return;}
            }
        });
        try(var input=new BufferedReader(new InputStreamReader(System.in))) {
            for(String line;(line=input.readLine())!=null;) {
                if(acceptance && line.startsWith("chat ")) {
                    int sequence=Integer.parseInt(line.substring(5));
                    for(int i=sequence%5;i<bots.size();i+=5) bots.get(i).send(new ClientChatMessagePacket(
                            "Lobby "+sequence+" @FclProbe0",System.currentTimeMillis(),0,null,0,new EmptyAcknowledgements(),(byte)0));
                    continue;
                }
                if(features && line.startsWith("act ")) {
                    var parts=line.split(" ",3);
                    var bot=bots.get(Integer.parseInt(parts[1]));
                    String action=parts[2];
                    if(action.equals("shift")) {
                        bot.send(new ClientInputPacket(false,false,false,false,false,true,false));
                        bot.send(new ClientInputPacket(false,false,false,false,false,false,false));
                    } else if(action.startsWith("say ")) {
                        bot.send(new ClientChatMessagePacket(action.substring(4),System.currentTimeMillis(),0,null,0,new EmptyAcknowledgements(),(byte)0));
                    } else if(action.equals("jump")) {
                        bot.send(new ClientPlayerAbilitiesPacket((byte)2));
                    } else if(action.equals("seat")) {
                        bot.send(new ClientHeldItemChangePacket((short)1));
                        bot.send(new ClientPlayerBlockPlacementPacket(PlayerHand.MAIN,new Pos(9,64,8),
                                net.minestom.server.instance.block.BlockFace.TOP,.5f,1,.5f,false,false,1));
                    } else if(action.equals("far") || action.equals("near")) {
                        bot.send(new ClientPlayerPositionAndRotationPacket(bot.spawn.add(action.equals("far")?10:0,0,0),true,false));
                    } else if(action.equals("move")) {
                        bot.send(new ClientPlayerPositionAndRotationPacket(bot.spawn.add(.4,0,.4),true,false));
                    } else bot.send(new ClientCommandChatPacket(action));
                    continue;
                }
                if(hub && line.startsWith("hub ")) {
                    String action=line.substring(4);
                    if(network && action.equals("exercise")) {
                        manual=false;
                        for(var bot:bots) Thread.startVirtualThread(bot::play);
                        continue;
                    }
                    bots.getFirst().hubInput(action);
                    if(action.equals("pause")) for(var bot:bots) bot.closeWindow();
                    continue;
                }
                if(line.equals("demo")) { bots.getFirst().send(new ClientCommandChatPacket("fcl demo")); continue; }
                if(line.equals("use")) {
                    bots.getFirst().send(new ClientUseItemPacket(PlayerHand.MAIN,1,0,0));
                    bots.getFirst().send(new ClientUseItemPacket(PlayerHand.OFF,2,0,0));
                    continue;
                }
                if(line.equals("spread")) { spread=true; continue; }
                if(line.equals("gather")) { spread=false; continue; }
                int n=Integer.parseInt(line);
                if(n<0 || n>50) throw new IllegalArgumentException();
                while(bots.size()>n) bots.removeLast().close();
                while(bots.size()<n) {
                    bots.add(new Load(bots.size(),port));
                    Thread.sleep(110);
                }
            }
        } finally {
            bots.forEach(Load::close);
        }
    }
}
