package com.artauction.notification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import com.artauction.notification.domain.Notification;
import com.artauction.notification.domain.NotificationType;
import org.junit.jupiter.api.Test;

class NotificationDomainTest {

    @Test
    void personalNotificationCanBeMarkedReadOnce() {
        Instant now = Instant.parse("2026-12-21T12:00:00Z");
        Notification n = Notification.userOutbid("evt-1", "Maya Rivera", UUID.randomUUID(), new BigDecimal("1500"), now);

        assertThat(n.isBroadcast()).isFalse();
        assertThat(n.isRead()).isFalse();
        assertThat(n.getType()).isEqualTo(NotificationType.USER_OUTBID);
        assertThat(n.getMessage()).contains("$1,500");

        assertThat(n.markRead(now.plusSeconds(5))).isTrue();
        assertThat(n.isRead()).isTrue();
        assertThat(n.markRead(now.plusSeconds(10))).isFalse();
    }

    @Test
    void broadcastNotificationIsSharedAndDoesNotMutateReadState() {
        Instant now = Instant.parse("2026-12-21T12:00:00Z");
        Notification n = Notification.auctionEndingSoon("evt-2", UUID.randomUUID(), new BigDecimal("1250.50"), now);

        assertThat(n.isBroadcast()).isTrue();
        assertThat(n.getRecipientId()).isEqualTo(Notification.BROADCAST_RECIPIENT);
        assertThat(n.getMessage()).contains("$1,250.50");
        assertThat(n.markRead(now.plusSeconds(2))).isFalse();
        assertThat(n.isRead()).isFalse();
    }

    @Test
    void rejectsBlankFields() {
        Instant now = Instant.parse("2026-12-21T12:00:00Z");
        assertThatThrownBy(() -> Notification.userOutbid("  ", "Maya", UUID.randomUUID(), BigDecimal.TEN, now))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Notification.userOutbid("evt-3", " ", UUID.randomUUID(), BigDecimal.TEN, now))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
