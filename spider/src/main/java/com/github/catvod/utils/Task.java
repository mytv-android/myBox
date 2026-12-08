package com.github.catvod.utils;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;

/**
 * 爬虫线程池（FongMi {@code Task} 的子集）。FongMi 返回 Guava {@code ListenableFuture} 的重载不提供
 * （myBox 不引入 Guava），这里只保留基于 JDK 类型的方法。
 */
public class Task {

    private static final ExecutorService EXECUTOR = Executors.newFixedThreadPool(Math.max(4, java.lang.Runtime.getRuntime().availableProcessors() * 2), daemon("spider-task"));
    private static final ExecutorService LARGE = Executors.newCachedThreadPool(daemon("spider-task-large"));
    private static final ExecutorService SERIAL = Executors.newSingleThreadExecutor(daemon("spider-task-serial"));
    private static final ScheduledExecutorService SCHEDULER = Executors.newSingleThreadScheduledExecutor(daemon("spider-task-scheduler"));

    public static ExecutorService executor() {
        return EXECUTOR;
    }

    public static ExecutorService largeExecutor() {
        return LARGE;
    }

    public static ScheduledExecutorService scheduler() {
        return SCHEDULER;
    }

    public static <T> CompletableFuture<T> failedFuture(Throwable error) {
        CompletableFuture<T> future = new CompletableFuture<>();
        future.completeExceptionally(error);
        return future;
    }

    public static Future<?> submit(Runnable task) {
        return EXECUTOR.submit(task);
    }

    public static Future<?> submitLarge(Runnable task) {
        return LARGE.submit(task);
    }

    public static void execute(Runnable task) {
        EXECUTOR.execute(task);
    }

    public static void executeSerial(Runnable task) {
        SERIAL.execute(task);
    }

    public static void schedule(Runnable task, long delay, TimeUnit unit) {
        SCHEDULER.schedule(task, delay, unit);
    }

    private static ThreadFactory daemon(String name) {
        return runnable -> {
            Thread thread = new Thread(runnable, name);
            thread.setDaemon(true);
            return thread;
        };
    }
}
