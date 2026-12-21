package com.meterian.factory.events;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class EventLinesFanOutTest {

    @Test
    void givesEachLineToEachDestinationInOrder() {
        List<String> calls = new ArrayList<>();
        EventLines fanOut = new EventLinesFanOut(List.of(line -> calls.add("first " + line),
                line -> calls.add("second " + line)));

        fanOut.append("a");
        fanOut.append("b");

        assertThat(calls).containsExactly("first a", "second a", "first b", "second b");
    }
}
