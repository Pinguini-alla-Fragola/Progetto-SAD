/**
 * Pagina di una comunicazione (/comunicazioni/{id}). Testo e allegati arrivano già nella pagina: qui si collegano le
 * parti che cambiano. Al Banco: quanti hanno confermato la lettura, i destinatari con ricerca, comune, tipo e filtro per
 * lettura, dieci alla volta, il promemoria a chi non ha letto tra quelli dei filtri e gli avvisi email non partiti. A
 * chi l'ha ricevuta: la conferma all'apertura, predefinita, oppure «Confermo la lettura» se il Banco ha scelto la
 * conferma esplicita.
 */
import { iscrivi, iscriviELeggi } from './aggiornamenti.js';
import { api } from './area-client.js';
import { avvisiEmail } from './avvisi-email.js';
import { el } from './dom.js';
import { DESTINATARI_PER_PAGINA, ElencoDestinatari, descriviDestinatario } from './elenco-destinatari.js';
import { articoloGiorno, formattaDataOra, formattaDataOraEstesa, ilGiorno } from './formato-data.js';
import { mostraAttesa, mostraEsito } from './esiti-form.js';

export { DESTINATARI_PER_PAGINA };

/** Pillole del filtro per lettura: valore, etichetta e quali destinatari tiene. */
const LETTURA = [
    ['lette', 'Hanno letto', riscontro => Boolean(riscontro.confermataIl)],
    ['non-lette', 'Non ancora', riscontro => !riscontro.confermataIl]
];

function percorso(id, parte = '') {
    return `/api/comunicazioni/${encodeURIComponent(id)}${parte}`;
}

function mostraErrore(nodo, errore) {
    mostraEsito(nodo, errore.messaggioServer || errore.message, { errore: true });
}

/** {@return esito del promemoria, detto con il numero di chi lo riceve} */
export function testoSollecito(sollecitati) {
    if (!sollecitati) return 'Hanno già confermato tutti: nessun promemoria da inviare.';
    return sollecitati === 1 ? 'Promemoria inviato a 1 destinatario.' : `Promemoria inviato a ${sollecitati} destinatari.`;
}

/**
 * {@return cosa dice la barra del promemoria: quanti lo riceverebbero, con i filtri attivi e senza chi l'ha già avuto
 * in questa visita}
 */
export function testoDaSollecitare(numero, { filtrato = false, giaSollecitati = false } = {}) {
    const verbo = numero === 1 ? 'non ha ancora letto' : 'non hanno ancora letto';
    const resto = giaSollecitati ? ' né ricevuto il promemoria' : '';
    return `${verbo}${resto}${filtrato ? ', con questi filtri' : ''}`;
}

/** {@return il testo del pulsante del promemoria per chi è nei filtri} */
export function azioneSollecito(numero) {
    return numero === 1 ? 'Promemoria a questo destinatario' : `Promemoria a questi ${numero}`;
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

/** Riga di un destinatario: nome, tipo e comune a sinistra, lettura a destra; l'email non partita solo se c'è. */
export function rigaDestinatario(riscontro, { omonimo = false, avviso } = {}) {
    const riga = el('li', null, 'riga-semplice');
    const chi = el('div');
    chi.append(el('strong', riscontro.nomeVisualizzato));
    const sotto = [descriviDestinatario(riscontro), omonimo ? 'ID account ' + riscontro.destinatarioId : null]
        .filter(Boolean);
    if (sotto.length) chi.append(el('span', sotto.join(' · '), 'sotto'));
    if (avviso?.stato === 'NON_RIUSCITO') chi.append(el('span', 'Email di avviso non inviata', 'sotto sotto-errore'));
    const stato = el('span', null, 'stato');
    stato.dataset.letta = String(Boolean(riscontro.confermataIl));
    const punto = el('span', null, 'punto');
    punto.setAttribute('aria-hidden', 'true');
    stato.append(punto, riscontro.confermataIl ? 'Letta ' + ilGiorno(formattaDataOra(riscontro.confermataIl)) : 'Non ancora');
    riga.append(chi, stato);
    return riga;
}

/**
 * Parte del Banco. Riscontri e avvisi email si leggono insieme all'apertura; dopo un promemoria o un nuovo invio delle
 * email si ridisegna solo quello che cambia, senza perdere filtri e pagina. Chi riceve un promemoria in questa visita
 * non è proposto per un secondo: il Banco può mandarlo a un comune, poi a un altro.
 */
function avviaComunicazioneInviata(pagina, id, segui) {
    const parte = selettore => pagina.querySelector(selettore);
    const conferme = parte('[data-conferme]');
    const numero = parte('[data-conferme-numero]');
    const testoConferme = parte('[data-conferme-testo]');
    const traccia = parte('[data-traccia]');
    const avvisoEmail = parte('[data-avviso-email]');
    const zonaSollecito = parte('[data-sollecito-zona]');
    const barraSollecito = parte('[data-sollecito-barra]');
    const testoSollecitare = parte('[data-sollecito-testo]');
    const sollecito = parte('[data-sollecito]');
    const azione = parte('[data-sollecito-azione]');
    const esitoSollecito = parte('[data-sollecito-esito]');
    const email = avvisiEmail(id, { aperto: () => pagina.isConnected });
    conferme.append(email.sezione);

    let riscontri = [];
    let omonimo = omonimi([]);
    const sollecitati = new Set();
    let inInvio = false;

    const elenco = new ElencoDestinatari(parte('[data-destinatari]'), {
        pillole: LETTURA,
        etichettaPillole: 'Filtra per lettura',
        filtroTipo: true,
        barra: zonaSollecito,
        riga: voce => rigaDestinatario(voce,
            { omonimo: omonimo(voce), avviso: email.avvisoDi(voce.destinatarioId) }),
        alDisegno: mostraSollecito
    });

    /** Chi riceverebbe il promemoria: chi non ha letto tra quelli dei filtri, tranne chi l'ha già avuto ora. */
    function daSollecitare() {
        return elenco.filtrate.filter(voce => !voce.confermataIl && !sollecitati.has(voce.destinatarioId));
    }

    function mostraSollecito() {
        const nonLetti = elenco.filtrate.filter(voce => !voce.confermataIl);
        const destinatari = nonLetti.filter(voce => !sollecitati.has(voce.destinatarioId));
        const { testo, comune, tipo } = elenco.stato;
        const filtrato = Boolean(testo.trim() || comune || tipo);
        barraSollecito.hidden = !destinatari.length;
        const frase = el('span');
        frase.append(el('strong', String(destinatari.length)), ' ' + testoDaSollecitare(destinatari.length,
            { filtrato, giaSollecitati: destinatari.length < nonLetti.length }));
        testoSollecitare.replaceChildren(frase);
        azione.textContent = azioneSollecito(destinatari.length);
        sollecito.disabled = inInvio;
    }

    function mostraConferme() {
        const totale = riscontri.length;
        const lette = riscontri.filter(riscontro => riscontro.confermataIl).length;
        const percentuale = totale ? Math.round(lette * 100 / totale) : 0;
        numero.textContent = `${lette} di ${totale}`;
        testoConferme.textContent = 'hanno confermato la lettura';
        traccia.setAttribute('aria-label', `${percentuale} per cento`);
        traccia.firstElementChild.style.width = percentuale + '%';
    }

    /** Il fatto «Avviso anche via email» vale solo se l'avviso è davvero partito o sta partendo. */
    function mostraEmail() {
        avvisoEmail.hidden = !email.inviatiViaEmail();
    }

    /** Ogni lettura dei riscontri ha un numero d'ordine: una risposta partita prima di quella mostrata si scarta. */
    let partite = 0;
    let mostrata = 0;

    /** Mostra i riscontri della lettura {@code numero}; {@return false se ne è già mostrata una partita dopo} */
    function mostraRiscontri(numero, letti) {
        if (numero < mostrata) return false;
        mostrata = numero;
        riscontri = letti.map(riscontro => ({ ...riscontro, nome: riscontro.nomeVisualizzato }));
        omonimo = omonimi(riscontri);
        mostraConferme();
        elenco.imposta(riscontri);
        return true;
    }

    async function carica() {
        const numero = ++partite;
        conferme.setAttribute('aria-busy', 'true');
        try {
            const [letti] = await Promise.all([api(percorso(id, '/riscontri')), email.carica()]);
            mostraEmail();
            // Mentre si aspettavano gli avvisi email una rilettura può aver già mostrato riscontri più recenti: restano
            // quelli, ridisegnati con gli avvisi appena letti.
            if (!mostraRiscontri(numero, letti)) elenco.disegna();
        } catch (errore) {
            if (numero < mostrata) return;
            testoConferme.textContent = 'Conferme di lettura non disponibili. Ricarica la pagina per riprovare.';
            elenco.mostraProblema(errore.messaggioServer || errore.message);
        } finally {
            conferme.removeAttribute('aria-busy');
        }
    }

    /**
     * Rilettura automatica (#441): le conferme arrivate compaiono tenendo ricerca, comune, tipo, filtro per lettura e
     * pagina dell'elenco, e chi ha già avuto il promemoria in questa visita. Se la lettura non riesce resta l'elenco di
     * prima; una risposta superata da una lettura partita dopo non ridisegna nulla.
     */
    async function aggiornaRiscontri({ automatica = false } = {}) {
        const numero = ++partite;
        mostraRiscontri(numero, await api(percorso(id, '/riscontri'), { automatica }));
    }

    /**
     * Senza filtri e senza promemoria già mandati in questa visita va a tutti quelli che non hanno letto, come il
     * server fa da sé; altrimenti a quelli dell'elenco, e il server tiene solo chi non ha ancora confermato.
     */
    async function sollecita() {
        const destinatari = daSollecitare();
        if (!destinatari.length) return;
        const tutti = !sollecitati.size && destinatari.length === riscontri.filter(voce => !voce.confermataIl).length;
        inInvio = true;
        sollecito.disabled = true;
        mostraAttesa(esitoSollecito, 'Invio del promemoria');
        try {
            const risposta = await api(percorso(id, '/sollecito'), tutti ? { method: 'POST' }
                : { method: 'POST', body: { destinatari: destinatari.map(voce => voce.destinatarioId) } });
            for (const voce of destinatari) sollecitati.add(voce.destinatarioId);
            mostraEsito(esitoSollecito, testoSollecito(risposta?.sollecitati));
            esitoSollecito.focus();
            await email.carica();
            mostraEmail();
        } catch (errore) {
            mostraErrore(esitoSollecito, errore);
        } finally {
            inInvio = false;
            elenco.disegna();
        }
    }

    email.alCambio = () => {
        mostraEmail();
        elenco.disegna();
    };
    sollecito.addEventListener('click', () => void sollecita());
    return iscriviELeggi(segui, 'comunicazioni', aggiornaRiscontri, carica, { id });
}

/**
 * {@return la frase della conferma fino all'articolo, perché la data la segue in un elemento a parte: chi ha usato il
 * pulsante l'ha confermata lui, all'apertura è confermata e basta}
 */
export function testoConferma(allApertura, data) {
    return (allApertura ? 'Lettura confermata ' : 'Hai confermato la lettura ') + articoloGiorno(data);
}

/** Codice del 409 con cui il server rifiuta la conferma all'apertura dopo che il Banco ha scelto il pulsante. */
export const CODICE_CONFERMA_CON_PULSANTE = 'CONFERMA_CON_PULSANTE';

/**
 * Parte di chi ha ricevuto la comunicazione: la conferma di lettura, una volta sola. Con il pulsante la chiede chi
 * legge; con la conferma all'apertura scelta dal Banco la pagina la chiede da sola appena è pronta, e se non riesce
 * offre «Riprova». La richiesta dice da dove arriva: se il Banco intanto ha scelto il pulsante, la conferma
 * all'apertura non vale, il riscontro resta da dare e la pagina si ricarica con «Confermo la lettura». La frase
 * mostrata segue il riscontro salvato, anche quando era già stato dato in un'altra scheda.
 *
 * @param {() => void} ricarica ricarica la pagina, sostituibile nei test
 * @returns {Promise<void> | undefined} la conferma all'apertura, se la pagina la chiede da sola
 */
function collegaConfermaLettura(pagina, id, ricarica) {
    const scheda = pagina.querySelector('[data-conferma]');
    const pulsante = scheda?.querySelector('[data-conferma-lettura]');
    if (!pulsante) return undefined;
    const allApertura = scheda.dataset.allApertura === 'true';
    const origine = allApertura ? 'APERTURA' : 'PULSANTE';
    const richiesta = scheda.querySelector('[data-da-confermare], [data-in-conferma]');
    const fatta = scheda.querySelector('[data-confermata]');
    const frase = scheda.querySelector('[data-confermata-frase]');
    const quando = scheda.querySelector('[data-confermata-il]');
    const tappa = scheda.querySelector('[data-tappa-conferma]');
    const esito = scheda.querySelector('[data-conferma-esito]');

    async function conferma({ sposta = true } = {}) {
        pulsante.disabled = true;
        scheda.setAttribute('aria-busy', 'true');
        mostraEsito(esito, '');
        try {
            const riscontro = await api(percorso(id, '/ricezione?origine=' + origine), { method: 'POST' });
            const { confermataIl, confermataAllApertura } = riscontro;
            const data = formattaDataOra(confermataIl);
            // All'apertura la frase dice la data per intero: «Lettura confermata il 12 luglio 2026, 07:00».
            quando.textContent = confermataAllApertura ? formattaDataOraEstesa(confermataIl) : data;
            quando.dateTime = confermataIl;
            if (frase) frase.textContent = testoConferma(confermataAllApertura, quando.textContent);
            if (tappa) {
                tappa.dataset.fatta = '';
                tappa.querySelector('[data-tappa-quando]').textContent = data;
            }
            richiesta.hidden = true;
            fatta.hidden = false;
            // Il pulsante sparisce: il fuoco passa alla conferma. All'apertura resta dov'è, all'inizio della pagina.
            if (sposta) fatta.focus();
            // Il contatore delle comunicazioni da confermare nel menu si aggiorna da solo.
            document.dispatchEvent(new Event('comunicazioni:ricezione-confermata'));
        } catch (errore) {
            mostraErrore(esito, errore);
            if (errore.codice === CODICE_CONFERMA_CON_PULSANTE) {
                // Il riscontro non c'è: la pagina nuova mostra «Confermo la lettura». Intanto niente «Riprova».
                ricarica();
                return;
            }
            pulsante.hidden = false;
            pulsante.disabled = false;
        } finally {
            scheda.removeAttribute('aria-busy');
        }
    }

    pulsante.addEventListener('click', () => conferma());
    return allApertura ? conferma({ sposta: false }) : undefined;
}

/**
 * Avvio della pagina: la parte del Banco se la pagina ha le conferme, altrimenti quella di chi l'ha ricevuta.
 *
 * @param {Document} [documento] pagina della comunicazione
 * @param {{segui?: typeof iscrivi, ricarica?: () => void}} [dipendenze] iscrizione agli aggiornamenti automatici e
 *     ricarica della pagina, sostituibili nei test
 */
export function avviaComunicazione(documento = document, { segui = iscrivi, ricarica = () => location.reload() } = {}) {
    const pagina = documento.getElementById('contenuto');
    const id = pagina?.dataset.comunicazioneId;
    if (!id) return undefined;
    if (pagina.querySelector('[data-conferme]')) return avviaComunicazioneInviata(pagina, id, segui);
    return collegaConfermaLettura(pagina, id, ricarica);
}
