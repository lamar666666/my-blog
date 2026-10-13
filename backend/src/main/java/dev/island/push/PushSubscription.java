package dev.island.push;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.Instant;

@TableName("push_subscription")
public class PushSubscription {
    @TableId(type = IdType.AUTO)
    public Long id;
    public String endpoint;
    public String p256dh;
    public String auth;
    public Instant createdAt;
}
