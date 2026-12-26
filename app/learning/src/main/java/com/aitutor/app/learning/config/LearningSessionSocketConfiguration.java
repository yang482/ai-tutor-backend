package com.aitutor.app.learning.config;

import com.aitutor.app.learning.study.socket.LearningSessionSockets;
import com.aitutor.shared.web.cors.WebOriginPolicy;
import jakarta.servlet.Filter;
import jakarta.servlet.ServletContextEvent;
import jakarta.servlet.ServletContextListener;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.websocket.DeploymentException;
import jakarta.websocket.server.ServerContainer;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.boot.web.servlet.ServletContextInitializer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.web.cors.CorsUtils;

@Configuration(proxyBeanMethods = false)
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@EnableScheduling
class LearningSessionSocketConfiguration {
    @Bean
    ServletContextInitializer learningSocketEndpoint(LearningSessionSockets sockets) {
        return servletContext -> servletContext.addListener(new ServletContextListener() {
            @Override
            public void contextInitialized(ServletContextEvent event) {
                var container = (ServerContainer) event.getServletContext()
                    .getAttribute(ServerContainer.class.getName());
                try {
                    container.addEndpoint(sockets.studentEndpoint("/api/learning/sessions/{sessionId}/updates"));
                    container.addEndpoint(sockets.parentEndpoint(
                        "/api/parent/students/{studentId}/sessions/{sessionId}/updates"));
                } catch (DeploymentException exception) {
                    throw new IllegalStateException("Could not register the learning session WebSockets", exception);
                }
            }
        });
    }

    @Bean
    FilterRegistrationBean<Filter> learningSocketOrigin(WebOriginPolicy originPolicy) {
        var registration = new FilterRegistrationBean<Filter>((request, response, chain) -> {
            var httpRequest = (HttpServletRequest) request;
            if ("websocket".equalsIgnoreCase(httpRequest.getHeader("Upgrade"))
                && CorsUtils.isCorsRequest(httpRequest)
                && !originPolicy.allows(httpRequest.getHeader("Origin"))) {
                ((HttpServletResponse) response).sendError(HttpServletResponse.SC_FORBIDDEN);
                return;
            }
            chain.doFilter(request, response);
        });
        registration.addUrlPatterns("/api/learning/sessions/*", "/api/parent/students/*");
        return registration;
    }
}
