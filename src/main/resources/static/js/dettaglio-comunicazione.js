/**
 * Pagina di una comunicazione (/comunicazioni/{id}). Testo e allegati arrivano già nella pagina: qui si collegano le
 * parti che cambiano. Al Banco: quanti hanno confermato la lettura, i destinatari dieci alla volta con il filtro per
 * lettura, il promemoria a chi non ha letto e gli avvisi email non partiti. A chi l'ha ricevuta: «Confermo la lettura».
 */
import { iscrivi } from './aggiornamenti.js';
import { api } from './area-client.js';
import { avvisiEmail } from './avvisi-email.js';
import { el } from './dom.js';
import { formattaDataOra } from './formato-data.js';

export const DESTINATARI_PER_PAGINA = 10;

/** Voci del filtro per lettura: valore, etichetta e quali destinatari tiene. */
const FILTRI = [
    ['', 'Tutti', () => true],
    ['lette', 'Hanno letto', riscontro => Boolean(riscontro.confermataIl)],
    ['non-lette', 'Non ancora', riscontro => !riscontro.confermataIl]
];

function percorso(id, parte = '') {
    return `/api/comunicazioni/${encodeURIComponent(id)}${parte}`;
}

function mostraErrore(nodo, errore) {
    nodo.textContent = errore.messaggioServer || errore.message;
    nodo.classList.add('picus-errore');
}

/** {@return esito del promemoria, detto con il numero di chi lo riceve} */
export function testoSollecito(sollecitati) {
    if (!sollecitati) return 'Hanno già confermato tutti: nessun promemoria da inviare.';
    return sollecitati === 1 ? 'Promemoria inviato a 1 destinatario.' : `Promemoria inviato a ${sollecitati} destinatari.`;
}

/** Nomi uguali, senza contare le maiuscole: sotto il nome serve l'identificativo per distinguerli. */
function omonimi(riscontri) {
    const conteggi = new Map();
    for (const { nomeVisualizzato } of riscontri) {
        const chiave = nomeVisualizzato.toLocaleLowerCase('it');
        conteggi.set(chiave, (conteggi.get(chiave) ?? 0) + 1);
    }
    return riscontro => conteggi.get(riscontro.nomeVisualizzato.toLocaleLowerCase('it')) > 1;
}

/** Riga di un destinatario: nome e comune a sinistra, lettura a destra; l'email non partita solo se c'è. */
export function rigaDestinatario(riscontro, { omonimo = false, avviso } = {}) {
    const riga = el('li', null, 'riga-semplice');
    const chi = el('div');
    chi.append(el('strong', riscontro.nomeVisualizzato));
    const sotto = [riscontro.comune, omonimo ? 'ID account ' + riscontro.destinatarioId : null].filter(Boolean);
    if (sotto.length) chi.append(el('span', sotto.join(' · '), 'sotto'));
    if (avviso?.stato === 'NON_RIUSCITO') chi.append(el('span', 'Email di avviso non inviata', 'sotto sotto-errore'));
    const stato = el('span', null, 'stato');
    stato.dataset.letta = String(Boolean(riscontro.confermataIl));
    const punto = el('span', null, 'punto');
    punto.setAttribute('aria-hidden', 'true');
    stato.append(punto, riscontro.confermataIl ? 'Letta il ' + formattaDataOra(riscontro.confermataIl) : 'Non ancora');
    riga.append(chi, stato);
    return riga;
}

/**
 * Parte del Banco. Riscontri e avvisi email si leggono insieme all'apertura; dopo un promemoria o un nuovo invio delle
 * email si ridisegna solo quello che cambia, senza perdere filtro e pagina.
 */
function avviaComunicazioneInviata(pagina, id, segui) {
    const parte = selettore => pagina.querySelector(selettore);
    const conferme = parte('[data-conferme]');
    const numero = parte('[data-conferme-numero]');
    const testoConferme = parte('[data-conferme-testo]');
    const traccia = parte('[data-traccia]');
    const sollecito = parte('[data-sollecito]');
    const esitoSollecito = parte('[data-sollecito-esito]');
    const avvisoEmail = parte('[data-avviso-email]');
    const filtro = parte('[data-filtro-lettura]');
    const righe = parte('[data-righe]');
    const esito = parte('[data-destinatari-esito]');
    const pagine = parte('[data-pagine]');
    const testoPagine = parte('[data-pagine-testo]');
    const precedenti = parte('[data-precedenti]');
    const successivi = parte('[data-successivi]');
    const email = avvisiEmail(id, { aperto: () => pagina.isConnected });
    conferme.append(email.sezione);

    const stato = { riscontri: [], filtro: '', pagina: 0 };
    const pulsantiFiltro = new Map();

    function mostraConferme() {
        const totale = stato.riscontri.length;
        const lette = stato.riscontri.filter(riscontro => riscontro.confermataIl).length;
        const percentuale = totale ? Math.round(lette * 100 / totale) : 0;
        numero.textContent = `${lette} di ${totale}`;
        testoConferme.textContent = 'hanno confermato la lettura';
        traccia.setAttribute('aria-label', `${percentuale} per cento`);
        traccia.firstElementChild.style.width = percentuale + '%';
        sollecito.hidden = lette === totale || sollecito.dataset.inviato === 'true';
    }

    function disegnaFiltri() {
        filtro.replaceChildren(...FILTRI.map(([valore, etichetta, tiene]) => {
            const pulsante = el('button', null, 'list-pill');
            pulsante.type = 'button';
            const quanti = stato.riscontri.filter(riscontro => tiene(riscontro)).length;
            pulsante.append(el('span', etichetta), el('b', String(quanti)));
            pulsante.addEventListener('click', () => {
                if (stato.filtro === valore) return;
                stato.filtro = valore;
                stato.pagina = 0;
                disegna();
            });
            pulsantiFiltro.set(valore, pulsante);
            return pulsante;
        }));
        filtro.hidden = !stato.riscontri.length;
    }

    function disegna(fuocoPagine = false) {
        for (const [valore, pulsante] of pulsantiFiltro) pulsante.setAttribute('aria-pressed', String(valore === stato.filtro));
        const tiene = FILTRI.find(([valore]) => valore === stato.filtro)[2];
        const scelti = stato.riscontri.filter(riscontro => tiene(riscontro));
        const pagineTotali = Math.max(1, Math.ceil(scelti.length / DESTINATARI_PER_PAGINA));
        stato.pagina = Math.min(stato.pagina, pagineTotali - 1);
        const primo = stato.pagina * DESTINATARI_PER_PAGINA;
        const visibili = scelti.slice(primo, primo + DESTINATARI_PER_PAGINA);
        const omonimo = omonimi(stato.riscontri);
        righe.replaceChildren(...visibili.map(riscontro => rigaDestinatario(riscontro,
            { omonimo: omonimo(riscontro), avviso: email.avvisoDi(riscontro.destinatarioId) })));
        righe.hidden = !visibili.length;
        esito.classList.remove('picus-errore');
        esito.textContent = stato.riscontri.length && !scelti.length ? 'Nessun destinatario con questo filtro.' : '';
        testoPagine.textContent = scelti.length ? `${primo + 1}–${primo + visibili.length} di ${scelti.length}` : '';
        precedenti.disabled = stato.pagina === 0;
        successivi.disabled = stato.pagina + 1 >= pagineTotali;
        pagine.hidden = pagineTotali === 1;
        // Il pulsante premuto può diventare inattivo: il fuoco passa al conteggio, che dice dove si è arrivati.
        if (fuocoPagine) testoPagine.focus({ preventScroll: true });
    }

    function vaiA(numeroPagina) {
        stato.pagina = numeroPagina;
        disegna(true);
    }

    /** Il fatto «Avviso anche via email» vale solo se l'avviso è davvero partito o sta partendo. */
    function mostraEmail() {
        avvisoEmail.hidden = !email.inviatiViaEmail();
    }

    async function carica() {
        conferme.setAttribute('aria-busy', 'true');
        try {
            const [riscontri] = await Promise.all([api(percorso(id, '/riscontri')), email.carica()]);
            stato.riscontri = riscontri;
            mostraConferme();
            mostraEmail();
            disegnaFiltri();
            disegna();
        } catch (errore) {
            testoConferme.textContent = 'Conferme di lettura non disponibili. Ricarica la pagina per riprovare.';
            mostraErrore(esito, errore);
        } finally {
            conferme.removeAttribute('aria-busy');
        }
    }

    /**
     * Rilettura automatica (#441): le conferme di lettura arrivate compaiono senza cambiare filtro e pagina. Il fuoco
     * su un filtro resta sullo stesso filtro, ridisegnato con il nuovo conteggio.
     */
    async function aggiornaRiscontri({ automatica = false } = {}) {
        const conFuoco = [...pulsantiFiltro].find(([, pulsante]) => pulsante === globalThis.document?.activeElement);
        stato.riscontri = await api(percorso(id, '/riscontri'), { automatica });
        mostraConferme();
        disegnaFiltri();
        disegna();
        if (conFuoco) pulsantiFiltro.get(conFuoco[0])?.focus();
    }

    email.alCambio = () => {
        mostraEmail();
        disegna();
    };
    segui('comunicazioni', aggiornaRiscontri, { id });
    testoPagine.tabIndex = -1;
    precedenti.addEventListener('click', () => vaiA(stato.pagina - 1));
    successivi.addEventListener('click', () => vaiA(stato.pagina + 1));
    sollecito.addEventListener('click', async () => {
        sollecito.disabled = true;
        esitoSollecito.classList.remove('picus-errore');
        esitoSollecito.textContent = 'Invio del promemoria…';
        try {
            const risposta = await api(percorso(id, '/sollecito'), { method: 'POST' });
            esitoSollecito.textContent = testoSollecito(risposta?.sollecitati);
            // Un promemoria per visita: chi vuole mandarne un altro ricarica la pagina, con le conferme aggiornate.
            sollecito.dataset.inviato = 'true';
            sollecito.hidden = true;
            esitoSollecito.focus();
            await email.carica();
            mostraEmail();
            disegna();
        } catch (errore) {
            mostraErrore(esitoSollecito, errore);
        } finally {
            sollecito.disabled = false;
        }
    });
    return carica();
}

/** Parte di chi ha ricevuto la comunicazione: la conferma di lettura, una volta sola. */
function collegaConfermaLettura(pagina, id) {
    const pulsante = pagina.querySelector('[data-conferma-lettura]');
    if (!pulsante) return;
    const richiesta = pagina.querySelector('[data-da-confermare]');
    const fatta = pagina.querySelector('[data-confermata]');
    const quando = pagina.querySelector('[data-confermata-il]');
    const esito = pagina.querySelector('[data-conferma-esito]');
    pulsante.addEventListener('click', async () => {
        pulsante.disabled = true;
        esito.classList.remove('picus-errore');
        esito.textContent = '';
        try {
            const confermataIl = await api(percorso(id, '/ricezione'), { method: 'POST' });
            quando.textContent = formattaDataOra(confermataIl);
            quando.dateTime = confermataIl;
            richiesta.hidden = true;
            fatta.hidden = false;
            fatta.focus();
            // Il contatore delle comunicazioni da confermare nel menu si aggiorna da solo.
            document.dispatchEvent(new Event('comunicazioni:ricezione-confermata'));
        } catch (errore) {
            mostraErrore(esito, errore);
            pulsante.disabled = false;
        }
    });
}

/**
 * Avvio della pagina: la parte del Banco se la pagina ha le conferme, altrimenti quella di chi l'ha ricevuta.
 *
 * @param {Document} [documento] pagina della comunicazione
 * @param {{segui?: typeof iscrivi}} [dipendenze] iscrizione agli aggiornamenti automatici, sostituibile nei test
 */
export function avviaComunicazione(documento = document, { segui = iscrivi } = {}) {
    const pagina = documento.getElementById('contenuto');
    const id = pagina?.dataset.comunicazioneId;
    if (!id) return undefined;
    if (pagina.querySelector('[data-conferme]')) return avviaComunicazioneInviata(pagina, id, segui);
    collegaConfermaLettura(pagina, id);
    return undefined;
}
