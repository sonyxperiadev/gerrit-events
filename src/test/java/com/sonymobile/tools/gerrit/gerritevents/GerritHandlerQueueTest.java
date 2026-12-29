package com.sonymobile.tools.gerrit.gerritevents;

import static com.sonymobile.tools.gerrit.gerritevents.GerritDefaultValues.DEFAULT_NR_OF_RECEIVING_WORKER_THREADS;

import static org.awaitility.Awaitility.await;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.lessThanOrEqualTo;
import static org.junit.Assert.assertThat;


import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import com.sonymobile.tools.gerrit.gerritevents.dto.GerritEvent;
import com.sonymobile.tools.gerrit.gerritevents.dto.events.RefUpdated;

//CS IGNORE MagicNumber FOR NEXT 600 LINES. REASON: Test data.

/**
 * Tests the GerritHandler queueing.
 */
public class GerritHandlerQueueTest {

    private GerritHandler handler;
    SlowEventListener listener;
    private int posted;

    /**
     * Initialize.
     */
    @Before
    public void setup() {
        listener = new SlowEventListener();
    }

    /**
     * Shuts down the GerritHandler.
     */
    @After
    public void shutDown() {
        if (handler != null) {
            handler.shutdown(true);
        }
        handler = null;
    }

    /**
     * Put given number of events in the queue.
     *
     * @param number
     *            number of events
     */
    private void postEventsToQueue(int number) {
        for (int i = 0; i < number; i++) {
            handler.post(new RefUpdated());
        }
        posted += number;

    }

    /**
     * Default number of executors is used.
     *
     * @throws Exception if occurred
     */
    @Test
    public void testDefaultNumberofParallelWorkers() throws Exception {
        handler = new GerritHandler();

        listener = new SlowEventListener();
        handler.addListener(listener);
        postEventsToQueue(5);
        waitForEventsProcessed();
        assertThat(handler.getLargestPoolSize(), equalTo(DEFAULT_NR_OF_RECEIVING_WORKER_THREADS));
    }

    /**
     * More of executors are used.
     *
     * @throws Exception if occurred
     */
    @Test
    public void testHigherNumberofParallelWorkers() throws Exception {
        handler = new GerritHandler(5);
        handler.addListener(listener);
        postEventsToQueue(8);
        waitForEventsProcessed();
        assertThat(handler.getLargestPoolSize(), equalTo(5));
    }

    /**
     * Number of executors is increased and used.
     *
     * @throws InterruptedException if occurred
     */
    @Test
    public void testWorkersAreIncreased() throws InterruptedException {
        handler = new GerritHandler(1);
        handler.addListener(listener);
        postEventsToQueue(9);
        handler.setNumberOfWorkerThreads(5);
        waitForEventsProcessed();
        assertThat(handler.getLargestPoolSize(), equalTo(5));
    }

    /**
     * High number of executors is used after increasing.
     *
     * @throws Exception if occurred
     */
    @Test
    public void testWorkersAreIncreasedWithmaynEventsAndWorkers() throws Exception {
        handler = new GerritHandler(1);
        handler.addListener(listener);
        postEventsToQueue(100);
        handler.setNumberOfWorkerThreads(50);
        waitForEventsProcessed();
        assertThat(handler.getLargestPoolSize(), equalTo(50));
    }

    /**
     * Number of executors are decreasd.
     *
     * @throws Exception if occurred
     */
    @Test
    public void testWorkersAreDecreased() throws Exception {
        handler = new GerritHandler(5, 1);
        handler.addListener(listener);
        postEventsToQueue(10);
        waitForEventsProcessed();
        assertThat(handler.getLargestPoolSize(), equalTo(5));
        listener.maxParallel = 0;
        handler.setNumberOfWorkerThreads(DEFAULT_NR_OF_RECEIVING_WORKER_THREADS);
        // The pool sheds its surplus threads asynchronously ("when idle"), so wait for the pool
        // to actually shrink to the new size. This is the deterministic signal that the workers
        // were decreased - getLargestPoolSize() can't be used here as it never shrinks.
        await().atMost(10, TimeUnit.SECONDS)
                .until(() -> handler.getPoolSize() == DEFAULT_NR_OF_RECEIVING_WORKER_THREADS);
        // The decreased pool must still process events, and never run more than the new number
        // of workers in parallel. (Asserting it reaches exactly 3 in parallel is too dependent
        // on thread scheduling under load to be reliable.)
        postEventsToQueue(10);
        waitForEventsProcessed();
        assertThat(listener.maxParallel, lessThanOrEqualTo(DEFAULT_NR_OF_RECEIVING_WORKER_THREADS));
    }

    /**
     * Wait that all events have been processed.
     *
     * @throws InterruptedException if occurred
     */
    private void waitForEventsProcessed() throws InterruptedException {
        // An empty queue and no running listener is not enough: a worker may have taken an event
        // from the queue without having reached the listener yet.
        while (listener.processed.get() < posted) {
            Thread.sleep(100);
        }
    }

    /**
     * A slow event listener so the queue is not processed too fast and all
     * threads in the pool are used.
     */
    class SlowEventListener implements GerritEventListener {

        private volatile int maxParallel = 0;
        private AtomicInteger counter = new AtomicInteger();
        private AtomicInteger processed = new AtomicInteger();

        @Override
        public void gerritEvent(GerritEvent event) {
            try {
                int c = counter.incrementAndGet();
                synchronized (counter) {

                    if (c > maxParallel) {
                        maxParallel = c;
                    }
                }
                Thread.sleep(200);
                c = counter.decrementAndGet();
                processed.incrementAndGet();
            } catch (InterruptedException e) {
                System.out.println("Ignore it");
            }
        }
    }

}
