package com.artauction.bidding.domain;

/** Domain port for serializing domain events to JSON (keeps Jackson out of the domain package). */
public interface EventSerializer {

    String toJson(Object event);
}
