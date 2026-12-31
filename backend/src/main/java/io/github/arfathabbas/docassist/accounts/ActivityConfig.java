package io.github.arfathabbas.docassist.accounts;

import io.github.arfathabbas.docassist.security.CurrentUser;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/** Notes each signed-in user's API use, and runs the clean-up of inactive users on a schedule. */
@Configuration(proxyBeanMethods = false)
class ActivityConfig {

    @Bean
    WebMvcConfigurer userActivityInterceptor(UserActivity activity) {
        return new WebMvcConfigurer() {
            @Override
            public void addInterceptors(InterceptorRegistry registry) {
                registry.addInterceptor(new HandlerInterceptor() {
                    @Override
                    public boolean preHandle(HttpServletRequest request, HttpServletResponse response,
                            Object handler) {
                        CurrentUser.id().ifPresent(activity::seen);
                        return true;
                    }
                }).addPathPatterns("/api/**");
            }
        };
    }

    @Configuration(proxyBeanMethods = false)
    @EnableScheduling
    @ConditionalOnProperty(name = "docassist.cleanup.enabled", havingValue = "true")
    static class Schedule {

        private final InactiveUsers inactiveUsers;

        Schedule(InactiveUsers inactiveUsers) {
            this.inactiveUsers = inactiveUsers;
        }

        @Scheduled(initialDelayString = "PT5M", fixedDelayString = "${docassist.cleanup.interval}")
        void removeInactiveUsers() {
            inactiveUsers.removeInactive();
        }
    }
}
