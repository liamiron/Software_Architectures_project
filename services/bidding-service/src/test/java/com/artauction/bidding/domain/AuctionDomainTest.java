package com.artauction.bidding.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.Test;

class AuctionDomainTest {

    private static final Instant START = Instant.parse("2026-12-20T10:00:00Z");
    private static final Instant MID = Instant.parse("2026-12-20T10:30:00Z");
    private static final Instant END = Instant.parse("2026-12-20T11:00:00Z");

    @Test
    void placesFirstAndSubsequentBidsWithStrictSequenceAndOutbidTracking() {
        UUID auctionId = UUID.randomUUID();
        Auction auction = Auction.openNew(auctionId, "artist-1", new BigDecimal("100"), new BigDecimal("150"), START, END);

        BidPlacedResult first = auction.placeBid(UUID.randomUUID(), "bidder-a", new BigDecimal("110"), MID);
        assertThat(first.bid().sequenceNumber()).isEqualTo(1L);
        assertThat(first.bid().amount()).isEqualByComparingTo("110.00");
        assertThat(first.previousBidderId()).isNull();
        assertThat(first.outbidAnotherUser()).isFalse();
        assertThat(auction.getCurrentPrice()).isEqualByComparingTo("110.00");
        assertThat(auction.getHighestBidderId()).isEqualTo("bidder-a");

        BidPlacedResult selfRaise = auction.placeBid(UUID.randomUUID(), "bidder-a", new BigDecimal("120.50"), MID.plusSeconds(1));
        assertThat(selfRaise.bid().sequenceNumber()).isEqualTo(2L);
        assertThat(selfRaise.previousBidderId()).isEqualTo("bidder-a");
        assertThat(selfRaise.outbidAnotherUser()).isFalse();

        BidPlacedResult outbid = auction.placeBid(UUID.randomUUID(), "bidder-b", new BigDecimal("130.00"), MID.plusSeconds(2));
        assertThat(outbid.bid().sequenceNumber()).isEqualTo(3L);
        assertThat(outbid.previousBidderId()).isEqualTo("bidder-a");
        assertThat(outbid.outbidAnotherUser()).isTrue();
        assertThat(auction.getBidCount()).isEqualTo(3);
    }

    @Test
    void rejectsBidsAtOrBelowCurrentPrice() {
        Auction auction = Auction.openNew(UUID.randomUUID(), "artist-1", new BigDecimal("100.00"), new BigDecimal("100.00"), START, END);

        assertThatThrownBy(() -> auction.placeBid(UUID.randomUUID(), "bidder-a", new BigDecimal("100.00"), MID))
                .isInstanceOf(BidTooLowException.class)
                .extracting(e -> ((BiddingException) e).getCode())
                .isEqualTo("BID_TOO_LOW");

        assertThatThrownBy(() -> auction.placeBid(UUID.randomUUID(), "bidder-a", new BigDecimal("99.99"), MID))
                .isInstanceOf(BidTooLowException.class);
    }

    @Test
    void enforcesServerUtcWindowAndStatus() {
        Auction open = Auction.openNew(UUID.randomUUID(), "artist-1", new BigDecimal("100.00"), new BigDecimal("100.00"), START, END);

        assertThatThrownBy(() -> open.placeBid(UUID.randomUUID(), "bidder-a", new BigDecimal("110.00"), START.minusMillis(1)))
                .isInstanceOf(AuctionNotOpenException.class)
                .extracting(e -> ((BiddingException) e).getCode())
                .isEqualTo("AUCTION_NOT_STARTED");

        // Exact endTimeUtc boundary is expired (strictly < endTimeUtc required).
        assertThatThrownBy(() -> open.placeBid(UUID.randomUUID(), "bidder-a", new BigDecimal("110.00"), END))
                .isInstanceOf(AuctionNotOpenException.class)
                .extracting(e -> ((BiddingException) e).getCode())
                .isEqualTo("AUCTION_EXPIRED");

        Auction closed = new Auction(
                UUID.randomUUID(), "artist-1", new BigDecimal("100.00"), new BigDecimal("100.00"),
                new BigDecimal("100.00"), null, 0, AuctionStatus.CLOSED, START, END);

        assertThatThrownBy(() -> closed.placeBid(UUID.randomUUID(), "bidder-a", new BigDecimal("110.00"), MID))
                .isInstanceOf(AuctionNotOpenException.class)
                .extracting(e -> ((BiddingException) e).getCode())
                .isEqualTo("AUCTION_CLOSED");
    }

    @Test
    void rejectsInvalidInputsAndConstructionInvariants() {
        Auction auction = Auction.openNew(UUID.randomUUID(), "artist-1", new BigDecimal("100.00"), BigDecimal.ZERO, START, END);

        assertThatThrownBy(() -> auction.placeBid(UUID.randomUUID(), " ", new BigDecimal("110.00"), MID))
                .isInstanceOf(InvalidBidException.class);
        assertThatThrownBy(() -> auction.placeBid(UUID.randomUUID(), null, new BigDecimal("110.00"), MID))
                .isInstanceOf(InvalidBidException.class);
        assertThatThrownBy(() -> auction.placeBid(UUID.randomUUID(), "artist-1", new BigDecimal("110.00"), MID))
                .isInstanceOf(InvalidBidException.class);
        assertThatThrownBy(() -> auction.placeBid(UUID.randomUUID(), "bidder-a", null, MID))
                .isInstanceOf(InvalidBidException.class);
        assertThatThrownBy(() -> auction.placeBid(UUID.randomUUID(), "bidder-a", BigDecimal.ZERO, MID))
                .isInstanceOf(InvalidBidException.class);
        assertThatThrownBy(() -> auction.placeBid(UUID.randomUUID(), "bidder-a", new BigDecimal("110.123"), MID))
                .isInstanceOf(InvalidBidException.class);

        assertThatThrownBy(() -> Auction.openNew(UUID.randomUUID(), " ", new BigDecimal("10.00"), BigDecimal.ZERO, START, END))
                .isInstanceOf(InvalidBidException.class);
        assertThatThrownBy(() -> Auction.openNew(UUID.randomUUID(), "artist-1", BigDecimal.ZERO, BigDecimal.ZERO, START, END))
                .isInstanceOf(InvalidBidException.class);
        assertThatThrownBy(() -> Auction.openNew(UUID.randomUUID(), "artist-1", new BigDecimal("10.123"), BigDecimal.ZERO, START, END))
                .isInstanceOf(InvalidBidException.class);
        assertThatThrownBy(() -> Auction.openNew(UUID.randomUUID(), "artist-1", new BigDecimal("10.00"), new BigDecimal("-1.00"), START, END))
                .isInstanceOf(InvalidBidException.class);
        assertThatThrownBy(() -> Auction.openNew(UUID.randomUUID(), "artist-1", new BigDecimal("10.00"), new BigDecimal("1.123"), START, END))
                .isInstanceOf(InvalidBidException.class);
        assertThatThrownBy(() -> Auction.openNew(UUID.randomUUID(), "artist-1", new BigDecimal("10.00"), BigDecimal.ZERO, END, START))
                .isInstanceOf(InvalidBidException.class);

        assertThatThrownBy(() -> new Auction(
                UUID.randomUUID(), "artist-1", new BigDecimal("10.00"), BigDecimal.ZERO,
                new BigDecimal("10.00"), null, -1, AuctionStatus.OPEN, START, END))
                .isInstanceOf(IllegalArgumentException.class);

        assertThatThrownBy(() -> new Bid(UUID.randomUUID(), UUID.randomUUID(), "bidder-a", new BigDecimal("10.00"), 0L, MID))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void closesExpiredAuctionEvaluatesReserveAndTracksOutboxLifecycle() {
        Auction noBidAuction = Auction.openNew(UUID.randomUUID(), "artist-1", new BigDecimal("100.00"), new BigDecimal("100.00"), START, END);
        assertThat(noBidAuction.isReserveMet()).isFalse();
        assertThat(noBidAuction.isEndingSoonNotified()).isFalse();
        noBidAuction.markEndingSoonNotified();
        assertThat(noBidAuction.isEndingSoonNotified()).isTrue();

        assertThatThrownBy(() -> noBidAuction.close(MID))
                .isInstanceOf(IllegalStateException.class);
        assertThat(noBidAuction.close(END)).isTrue();
        assertThat(noBidAuction.getStatus()).isEqualTo(AuctionStatus.CLOSED);
        assertThat(noBidAuction.getClosedAtUtc()).isEqualTo(END);
        // Closing an already-closed auction is idempotent.
        assertThat(noBidAuction.close(END.plusSeconds(10))).isFalse();

        Auction fundedAuction = Auction.openNew(UUID.randomUUID(), "artist-1", new BigDecimal("100.00"), new BigDecimal("150.00"), START, END);
        fundedAuction.placeBid(UUID.randomUUID(), "bidder-1", new BigDecimal("120.00"), MID);
        assertThat(fundedAuction.isReserveMet()).isFalse();
        fundedAuction.placeBid(UUID.randomUUID(), "bidder-2", new BigDecimal("150.00"), MID.plusSeconds(1));
        assertThat(fundedAuction.isReserveMet()).isTrue();

        OutboxEvent pending = OutboxEvent.pending(fundedAuction.getId(), BiddingEvents.BID_PLACED, "{}", MID);
        assertThat(pending.publishedAtUtc()).isNull();
        assertThat(pending.attempts()).isZero();

        OutboxEvent failed = pending.markFailed("broker unavailable");
        assertThat(failed.publishedAtUtc()).isNull();
        assertThat(failed.attempts()).isEqualTo(1);
        assertThat(failed.lastError()).isEqualTo("broker unavailable");

        OutboxEvent published = failed.markPublished(MID.plusSeconds(5));
        assertThat(published.publishedAtUtc()).isEqualTo(MID.plusSeconds(5));
        assertThat(published.attempts()).isEqualTo(2);
        assertThat(published.lastError()).isNull();
    }

    @Test
    void extendsEndTimeByFiveSecondsWhenValidBidArrivesInFinalFiveSeconds() {
        Auction auction = Auction.openNew(UUID.randomUUID(), "artist-1", new BigDecimal("100"), new BigDecimal("100"), START, END);

        // Bid with 10s remaining -> NO extension.
        BidPlacedResult normal = auction.placeBid(UUID.randomUUID(), "bidder-a", new BigDecimal("110"), END.minusSeconds(10));
        assertThat(normal.extended()).isFalse();
        assertThat(normal.endTimeUtc()).isEqualTo(END);

        // Bid with 2.5s remaining -> extends endTimeUtc to serverNowUtc + 5s.
        Instant snipeTime = END.minusMillis(2500);
        BidPlacedResult sniped = auction.placeBid(UUID.randomUUID(), "bidder-b", new BigDecimal("120"), snipeTime);
        assertThat(sniped.extended()).isTrue();
        assertThat(sniped.endTimeUtc()).isEqualTo(snipeTime.plusSeconds(5));
        assertThat(auction.getEndTimeUtc()).isEqualTo(snipeTime.plusSeconds(5));

        // Consecutive bid 1s before the new deadline -> extends again monotonically.
        Instant secondSnipe = sniped.endTimeUtc().minusSeconds(1);
        BidPlacedResult snipedAgain = auction.placeBid(UUID.randomUUID(), "bidder-a", new BigDecimal("130"), secondSnipe);
        assertThat(snipedAgain.extended()).isTrue();
        assertThat(snipedAgain.endTimeUtc()).isEqualTo(secondSnipe.plusSeconds(5));

        // Bid at or after the extended deadline is still rejected.
        assertThatThrownBy(() -> auction.placeBid(UUID.randomUUID(), "bidder-b", new BigDecimal("140"), snipedAgain.endTimeUtc()))
                .isInstanceOf(AuctionNotOpenException.class);
    }
}
