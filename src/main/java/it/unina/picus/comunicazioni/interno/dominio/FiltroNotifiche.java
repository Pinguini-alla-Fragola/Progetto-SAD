package it.unina.picus.comunicazioni.interno.dominio;

import it.unina.picus.comunicazioni.api.ComunicazioniApi.CategoriaNotifica;
import it.unina.picus.comunicazioni.api.ComunicazioniApi.TipoAvviso;
import java.util.Set;

/**
 * Notifiche cercate da un account: una categoria oppure tutte, eventualmente solo quelle non lette.
 *
 * @param categoria filtro scelto, {@code null} per tutte le categorie
 * @param soloNonLette {@code true} per tralasciare le notifiche già lette
 */
public record FiltroNotifiche(CategoriaNotifica categoria, boolean soloNonLette) {

    /** Tutte le notifiche, lette e non lette. */
    public static final FiltroNotifiche TUTTE = new FiltroNotifiche(null, false);

    /** {@return tipi che rispettano il filtro} */
    public Set<TipoAvviso> tipi() {
        return categoria == null ? TipoAvviso.notificabili() : categoria.tipi();
    }
}
