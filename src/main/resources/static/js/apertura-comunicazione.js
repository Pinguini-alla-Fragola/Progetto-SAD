/*
 * Indirizzo che apre una comunicazione ricevuta nella dashboard: il centro notifiche lo scrive, la sezione delle
 * comunicazioni lo legge.
 */
const PARAMETRO = 'comunicazione';

/** {@return dashboard dell'area con la comunicazione o il promemoria da aprire nella sezione Comunicazioni} */
export function indirizzoComunicazione(area, id) {
    return `/${area}/dashboard?${PARAMETRO}=${encodeURIComponent(id)}#comunicazioni`;
}

/**
 * {@return comunicazione chiesta dall'indirizzo della pagina, o null}. Il parametro si toglie subito: ricaricare la
 * pagina non la riapre, e la stessa notifica aperta di nuovo ricarica la pagina invece di cambiare solo sezione.
 */
export function comunicazioneDaAprire(finestra = window) {
    const indirizzo = new URL(finestra.location.href);
    const id = indirizzo.searchParams.get(PARAMETRO);
    if (!id) return null;
    indirizzo.searchParams.delete(PARAMETRO);
    finestra.history.replaceState(finestra.history.state, '', indirizzo.pathname + indirizzo.search + indirizzo.hash);
    return id;
}
