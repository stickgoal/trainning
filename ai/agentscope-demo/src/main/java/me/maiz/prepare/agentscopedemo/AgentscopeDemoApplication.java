package me.maiz.prepare.agentscopedemo;

import me.maiz.prepare.agentscopedemo.agent.AgentFactory;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
public class AgentscopeDemoApplication {

    public static void main(String[] args) {
//        AgentFactory.initOtelTraincing();
        SpringApplication.run(AgentscopeDemoApplication.class, args);
    }

}