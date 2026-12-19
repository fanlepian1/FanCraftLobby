package cn.fancraft.lobby.api;

import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/** 异步档案契约。调用方不可在游戏线程等待，失败以异常完成，禁止用空档案覆盖。 */
public interface PlayerStore extends AutoCloseable {
    record Profile(UUID id, String name, long visits, long totalMillis, long firstJoin, long lastJoin,String lastServer) {
        public Profile(UUID id,String name,long visits,long totalMillis,long firstJoin,long lastJoin) {
            this(id,name,visits,totalMillis,firstJoin,lastJoin,null);
        }
    }

    /** 成功生成后记录到访，返回最新档案。 */
    CompletableFuture<Profile> enter(UUID id, String name, long nowMillis);
    /** 累加本次尚未落盘的在线时长。 */
    CompletableFuture<Void> addTime(UUID id, long elapsedMillis);
    /** 无档案返回 empty，读取失败返回异常。 */
    CompletableFuture<Optional<Profile>> lookup(UUID id);
    /** 写入屏障，仅在之前的写任务均已结束后完成。 */
    CompletableFuture<Void> flush();
    @Override void close();
}
