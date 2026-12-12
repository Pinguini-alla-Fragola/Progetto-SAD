package it.unina.picus.rendicontazione.web;

import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Filtri del livello web della rendicontazione. */
@Configuration(proxyBeanMethods = false)
class FiltriWeb {

    /** Dopo la catena di sicurezza: un token assente o non valido riceve prima il suo {@code 401}. */
    @Bean
    FilterRegistrationBean<RegoleAccessoHttp> regoleAccessoHttp() {
        FilterRegistrationBean<RegoleAccessoHttp> registrazione = new FilterRegistrationBean<>(new RegoleAccessoHttp());
        registrazione.setOrder(0);
        registrazione.addUrlPatterns("/api/*");
        return registrazione;
    }
}
