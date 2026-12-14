package it.unina.picus.shared;

import java.time.Duration;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import org.springframework.web.servlet.resource.AbstractResourceResolver;
import org.springframework.web.servlet.resource.ResourceResolverChain;
import org.springframework.web.servlet.resource.ResourceUrlEncodingFilter;
import org.springframework.web.servlet.resource.VersionResourceResolver;

import jakarta.servlet.DispatcherType;
import jakarta.servlet.http.HttpServletRequest;

/**
 * Cache delle risorse statiche.
 *
 * <p>Moduli JS e fogli di stile hanno la versione nel percorso ({@code /js/{versione}/area.js}): i link scritti con
 * {@code @{/js/...}} nei template la ricevono da {@link ResourceUrlEncodingFilter}, e gli import relativi tra moduli
 * restano sotto lo stesso prefisso. Un percorso versionato non cambia mai contenuto, quindi il browser lo tiene un
 * anno senza chiedere nulla; con una nuova versione cambiano i link e si scaricano solo i file nuovi. Gli stessi file
 * senza versione si riconvalidano a ogni uso (304 grazie a Last-Modified), come le altre risorse.</p>
 *
 * <p>Un modulo JS con la versione di un rilascio precedente non c'è più (404): i moduli di una pagina devono venire
 * dallo stesso rilascio, perché un modulo vecchio può importare nomi che quello nuovo non esporta. La pagina aperta
 * prima del rilascio si ricarica da sola ({@code ricarica-versione.js}) e torna con i moduli nuovi. Un foglio di stile
 * di una versione precedente riceve invece quello attuale, senza la cache lunga: una pagina un po' diversa è meglio di
 * una pagina senza stile.</p>
 *
 * <p>Confini dei comuni, municipi e strade cambiano solo con una nuova versione dell'applicazione: il browser li tiene
 * per una settimana invece di riconvalidarli a ogni apertura della mappa (fino a 1 MB per comune). Sono dati riservati
 * agli utenti autenticati, quindi solo nella cache del browser. Le altre risorse statiche, compreso il modello CSV
 * delle OPT, seguono la politica di {@code spring.web.resources.cache}.</p>
 */
@Configuration(proxyBeanMethods = false)
class ConfigurazioneRisorseStatiche implements WebMvcConfigurer {

    static final Duration DURATA_DATI_CARTOGRAFICI = Duration.ofDays(7);
    static final Duration DURATA_RISORSE_VERSIONATE = Duration.ofDays(365);

    private static final String MODULI = "js";
    private static final String FOGLI_DI_STILE = "css";

    private static final CacheControl CACHE_VERSIONATE = CacheControl.maxAge(DURATA_RISORSE_VERSIONATE).cachePublic()
            .immutable();

    private final String versione = VersioneRisorse.calcola();

    @Override
    public void addResourceHandlers(ResourceHandlerRegistry registry) {
        registraVersionate(registry, MODULI, false);
        registraVersionate(registry, FOGLI_DI_STILE, true);
        CacheControl cache = CacheControl.maxAge(DURATA_DATI_CARTOGRAFICI).cachePrivate();
        registry.addResourceHandler("/dati/*.json").addResourceLocations("classpath:/static/dati/").setCacheControl(cache);
        registry.addResourceHandler("/dati/strade/*.json").addResourceLocations("classpath:/static/dati/strade/")
                .setCacheControl(cache);
    }

    private void registraVersionate(ResourceHandlerRegistry registry, String cartella, boolean versioniPrecedenti) {
        String posizione = "classpath:/static/" + cartella + "/";
        // I percorsi con la versione attuale: il gestore più specifico, con la cache lunga sulle sole risposte 200.
        registry.addResourceHandler("/" + cartella + "/" + versione + "/**").addResourceLocations(posizione)
                .setCacheControl(CACHE_VERSIONATE);
        // Gli stessi file senza versione; da qui i link prendono la versione.
        var catena = registry.addResourceHandler("/" + cartella + "/**").addResourceLocations(posizione)
                .setCacheControl(CacheControl.noCache()).resourceChain(true);
        if (versioniPrecedenti) {
            catena.addResolver(new VersioniPrecedenti());
        }
        catena.addResolver(new VersionResourceResolver().addFixedVersionStrategy(versione, "/**"));
    }

    /** Riscrive i link alle risorse versionate nelle pagine, anche in quelle di errore. */
    @Bean
    FilterRegistrationBean<ResourceUrlEncodingFilter> filtroRisorseVersionate() {
        var registrazione = new FilterRegistrationBean<>(new ResourceUrlEncodingFilter());
        registrazione.setDispatcherTypes(DispatcherType.REQUEST, DispatcherType.ERROR);
        return registrazione;
    }

    /** Un foglio di stile con la versione di un rilascio precedente riceve quello attuale, senza la cache lunga. */
    static final class VersioniPrecedenti extends AbstractResourceResolver {

        private static final Pattern CON_VERSIONE = Pattern.compile("[0-9a-f]{10}/(.+)");

        @Override
        protected Resource resolveResourceInternal(HttpServletRequest richiesta, String percorso,
                List<? extends Resource> cartelle, ResourceResolverChain catena) {
            Resource risorsa = catena.resolveResource(richiesta, percorso, cartelle);
            if (risorsa != null) {
                return risorsa;
            }
            Matcher versionato = CON_VERSIONE.matcher(percorso);
            return versionato.matches() ? catena.resolveResource(richiesta, versionato.group(1), cartelle) : null;
        }

        @Override
        protected String resolveUrlPathInternal(String percorso, List<? extends Resource> cartelle,
                ResourceResolverChain catena) {
            return catena.resolveUrlPath(percorso, cartelle);
        }
    }
}
