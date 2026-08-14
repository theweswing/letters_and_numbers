package dev.lettersandnumbers.api.config;

import dev.lettersandnumbers.api.logging.QueryTimingListener;
import javax.sql.DataSource;
import net.ttddyy.dsproxy.support.ProxyDataSource;
import net.ttddyy.dsproxy.support.ProxyDataSourceBuilder;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Wraps the Hikari-backed {@link DataSource} Spring Boot creates with datasource-proxy, so every
 * JDBC statement — JPA's and Flyway's alike — flows through {@link QueryTimingListener} for
 * docs/07-LOGGING-AND-MONITORING.md §6.1's query counting and timing.
 *
 * <p>A {@link BeanPostProcessor} rather than defining our own {@code DataSource} bean: replacing
 * the bean instance here (post-construction) leaves Boot's own Hikari configuration and shutdown
 * lifecycle untouched — the pool's {@code close()} is registered against the original {@code
 * HikariDataSource}, not this wrapper, since Spring resolves destruction callbacks from the
 * pre-post-processed bean. The {@code @Bean} method is {@code static} so this class never gets
 * instantiated as a regular bean before other post-processors have run, per Spring's own guidance
 * for {@code BeanFactoryPostProcessor}/{@code BeanPostProcessor} {@code @Bean} methods.
 */
@Configuration
public class DataSourceProxyConfig {

  @Bean
  static BeanPostProcessor dataSourceProxyBeanPostProcessor(
      ObjectProvider<QueryTimingListener> queryTimingListener) {
    return new BeanPostProcessor() {
      @Override
      public Object postProcessAfterInitialization(Object bean, String beanName) {
        if (bean instanceof DataSource dataSource && !(bean instanceof ProxyDataSource)) {
          return ProxyDataSourceBuilder.create(dataSource)
              .name("api")
              .listener(queryTimingListener.getObject())
              .build();
        }
        return bean;
      }
    };
  }
}
