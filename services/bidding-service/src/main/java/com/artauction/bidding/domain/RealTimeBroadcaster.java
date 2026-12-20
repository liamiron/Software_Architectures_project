package com.artauction.bidding.domain;

/**
 * Domain port for stateless real-time broadcasting to all viewers across all running replicas
 * (implemented via Redis Pub/Sub -> WebSocket fan-out, ADR-003).
 */
public interface RealTimeBroadcaster {

    void broadcast(AuctionRealtimeUpdate update);
}
