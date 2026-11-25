package com.example.reactive;

import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

public class HelloWorldDemo {

    public static void main(String[] args) throws InterruptedException {
//        Mono<String> task = Mono.fromSupplier(() -> {
//            System.out.println("doing greeting task");
//            return "hello world";});
//        System.out.println("task inited");
//        task.subscribe(System.out::println);


        Flux.range(1, 5)
                .publishOn(Schedulers.parallel())
                .map(n -> {
                    System.out.println("线程=" +Thread.currentThread().getName() +"n:"+n);
                    return "线程=" + Thread.currentThread().getName() + ",值=" + n;} )
                .subscribe(System.out::println);
        System.out.println( Thread.currentThread().getName() +"执行");
        Thread.sleep(1000);

    }

}
