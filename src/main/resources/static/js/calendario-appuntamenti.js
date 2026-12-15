import { api } from './area-client.js';
import { iscrivi } from './aggiornamenti.js';
import { el, elSvg } from './dom.js';
import { daIsoAOraDiRoma } from './fuso-roma.js';
import { LetturaRecente } from './lettura-recente.js';
import { registraErrore } from './registro-errori.js';

/*
 * Calendario degli appuntamenti di OPT e operatori (sezione «Calendario» della dashboard). Il mese è una tabella di
 * pulsanti, uno per giorno; accanto, o sotto sul telefono, gli appuntamenti del giorno scelto e i prossimi. Sul
 * telefono si vede solo la settimana del giorno scelto, finché non si apre il mese intero. Giorni e orari sono sempre
 * di Roma.
 */

/** API che elenca gli appuntamenti dei giorni indicati. */
export const PERCORSO = '/api/richieste/appuntamenti';
/** Sotto questa larghezza il calendario mostra una settimana alla volta. */
export const SCHERMO_TELEFONO = '(max-width: 660px)';
/** Giorni letti dopo la fine della griglia, per i «Prossimi» degli ultimi giorni del mese. */
export const GIORNI_DOPO = 35;
/** Il server accetta al massimo 92 giorni per lettura. */
const GIORNI_MASSIMI = 92;
/** Appuntamenti nella casella di un giorno; gli altri si contano con «+N». */
const EVENTI_PER_GIORNO = 2;
/** Appuntamenti elencati sotto «Prossimi». */
const PROSSIMI = 4;
const NON_LETTI = 'Non riusciamo a leggere gli appuntamenti. Riprova tra poco.';
const NESSUNO_NEL_GIORNO = 'Nessun appuntamento in questo giorno.';
const NESSUNO_DOPO = 'Nessun altro appuntamento nelle prossime settimane.';

const NOMI_STATO = Object.freeze({
    CONFERMATO: { chiave: 'confermato', testo: 'Confermato dal Banco' },
    PROPOSTA_DEL_BANCO: { chiave: 'tocca-a-te', testo: 'Proposta del Banco: rispondi' },
    IN_ATTESA_DEL_BANCO: { chiave: 'in-attesa', testo: 'Da confermare, in attesa del Banco' }
});
const FILTRI = Object.freeze({
    tutti: () => true,
    erogare: appuntamento => appuntamento.ruolo === 'EROGATORE',
    richieste: appuntamento => appuntamento.ruolo === 'RICHIEDENTE'
});

const MESE = new Intl.DateTimeFormat('it-IT', { month: 'long', year: 'numeric', timeZone: 'UTC' });
const GIORNO_ESTESO = new Intl.DateTimeFormat('it-IT',
    { weekday: 'long', day: 'numeric', month: 'long', timeZone: 'UTC' });
const GIORNO_BREVE = new Intl.DateTimeFormat('it-IT', { weekday: 'short', day: 'numeric', timeZone: 'UTC' });

const maiuscola = testo => testo.charAt(0).toUpperCase() + testo.slice(1);
const dueCifre = numero => String(numero).padStart(2, '0');

/** Data di calendario {@code 2026-12-09} come mezzanotte UTC, per i conti sui giorni senza fusi orari. */
function data(giorno) {
    const [anno, mese, numero] = giorno.split('-').map(Number);
    return new Date(Date.UTC(anno, mese - 1, numero));
}

const giornoDi = istante => istante.toISOString().slice(0, 10);

/** {@return il giorno spostato di n giorni, anche negativi} */
export function spostaGiorni(giorno, n) {
    const risultato = data(giorno);
    risultato.setUTCDate(risultato.getUTCDate() + n);
    return giornoDi(risultato);
}

/** {@return lo stesso giorno spostato di n mesi, o l'ultimo del mese se quel giorno non c'è} */
export function spostaMesi(giorno, n) {
    const partenza = data(giorno);
    const primo = new Date(Date.UTC(partenza.getUTCFullYear(), partenza.getUTCMonth() + n, 1));
    const ultimo = new Date(Date.UTC(primo.getUTCFullYear(), primo.getUTCMonth() + 1, 0)).getUTCDate();
    primo.setUTCDate(Math.min(partenza.getUTCDate(), ultimo));
    return giornoDi(primo);
}

/** {@return il primo giorno del mese del giorno dato} */
export const inizioMese = giorno => giorno.slice(0, 8) + '01';

/** {@return 0 per il lunedì, 6 per la domenica} */
const giornoDellaSettimana = giorno => (data(giorno).getUTCDay() + 6) % 7;

/**
 * Settimane della griglia del mese, dal lunedì alla domenica, con i giorni dei mesi vicini che le completano.
 *
 * @param {string} giorno un giorno qualsiasi del mese
 * @returns {string[][]} da quattro a sei settimane di sette giorni
 */
export function settimaneDelMese(giorno) {
    const primo = inizioMese(giorno);
    const ultimo = spostaGiorni(spostaMesi(primo, 1), -1);
    const settimane = [];
    let lunedi = spostaGiorni(primo, -giornoDellaSettimana(primo));
    while (lunedi <= ultimo) {
        const inizio = lunedi;
        settimane.push(Array.from({ length: 7 }, (_, i) => spostaGiorni(inizio, i)));
        lunedi = spostaGiorni(lunedi, 7);
    }
    return settimane;
}

/**
 * Giorni da leggere per il mese: tutta la griglia e qualche settimana dopo, entro il limite del server.
 *
 * @param {string} giorno un giorno qualsiasi del mese
 * @returns {{dal: string, al: string}} primo e ultimo giorno, compresi
 */
export function periodoDelMese(giorno) {
    const settimane = settimaneDelMese(giorno);
    const dal = settimane[0][0];
    const al = spostaGiorni(settimane.at(-1)[6], GIORNI_DOPO);
    const limite = spostaGiorni(dal, GIORNI_MASSIMI - 1);
    return { dal, al: al < limite ? al : limite };
}

/** {@return «Dicembre 2026»} */
export const nomeMese = giorno => maiuscola(MESE.format(data(giorno)));
/** {@return «mercoledì 9 dicembre»} */
export const nomeGiorno = giorno => GIORNO_ESTESO.format(data(giorno));
/** {@return «mer 9»} */
export const giornoBreve = giorno => GIORNO_BREVE.format(data(giorno)).replace('.', '');

/** {@return il giorno di oggi a Roma} */
export const oggiARoma = (adesso = new Date()) => daIsoAOraDiRoma(adesso.toISOString()).slice(0, 10);

/**
 * Appuntamento del server con giorno e ora di Roma, pronti per la griglia.
 *
 * @param {object} riga riga di {@link PERCORSO}
 * @returns {object} la riga con {@code giorno} ({@code 2026-12-09}) e {@code ora} ({@code 10:30})
 */
export function conGiornoEOra(riga) {
    const locale = daIsoAOraDiRoma(riga.dataOra);
    return { ...riga, giorno: locale.slice(0, 10), ora: locale.slice(11, 16) };
}

/** {@return chiave e testo dello stato mostrato} */
export const statoVisibile = appuntamento => NOMI_STATO[appuntamento.stato] ?? NOMI_STATO.IN_ATTESA_DEL_BANCO;

/** {@return gli appuntamenti che il filtro lascia vedere} */
export const filtrati = (appuntamenti, filtro) => appuntamenti.filter(FILTRI[filtro] ?? FILTRI.tutti);

/**
 * Appuntamenti di un mese che contano ancora: quelli di oggi e dei giorni dopo. I giorni passati restano nella
 * griglia, ma non sono più da erogare né da seguire.
 *
 * @param {object[]} appuntamenti appuntamenti con il giorno di Roma
 * @param {string} mese mese da contare, come {@code 2026-12}
 * @param {string} oggi giorno di oggi a Roma
 * @returns {object[]} gli appuntamenti del mese da oggi in poi
 */
export const ancoraDaVenire = (appuntamenti, mese, oggi) =>
    appuntamenti.filter(appuntamento => appuntamento.giorno.startsWith(mese) && appuntamento.giorno >= oggi);

function icona(nome) {
    const svg = elSvg('svg', { class: 'icon', 'aria-hidden': 'true' });
    svg.append(elSvg('use', { href: '/img/icons.svg#' + nome }));
    return svg;
}

function riga(nomeIcona, testo) {
    const nodo = el('span', null, 'appuntamento-riga');
    nodo.append(icona(nomeIcona), el('span', testo));
    return nodo;
}

const DESTINATARI = Object.freeze({ PERSONA: 'Persona', NUCLEO: 'Nucleo' });
const RUOLI_EROGATORE = Object.freeze({ OPERATORE: 'Operatore del Banco', OPT: 'Organizzazione partner' });

/** Righe di chi riceve la misura, per chi la eroga, o di chi la eroga e del referente, per la OPT che l'ha chiesta. */
function righePersone(appuntamento) {
    if (appuntamento.ruolo !== 'RICHIEDENTE') {
        const chi = DESTINATARI[appuntamento.tipoDestinatario] ?? 'Persona';
        return [riga('people', appuntamento.comune ? chi + ' · ' + appuntamento.comune : chi)];
    }
    const righe = [];
    const { erogatore, referente } = appuntamento;
    if (erogatore) {
        const ruolo = RUOLI_EROGATORE[erogatore.ruolo];
        righe.push(riga('people', 'Con ' + erogatore.nome + (ruolo ? ' · ' + ruolo : '')));
    }
    const nome = [referente?.nome, referente?.cognome].filter(Boolean).join(' ');
    const telefono = referente?.telefono?.replaceAll(' ', '\u00a0');
    if (nome || telefono) {
        righe.push(riga('profile', [nome ? 'Referente ' + nome : 'Referente', telefono].filter(Boolean).join(' · ')));
    }
    return righe;
}

/**
 * Scheda di un appuntamento: apre la pagina della richiesta, con il ritorno al calendario.
 *
 * @param {object} appuntamento appuntamento con giorno e ora
 * @param {boolean} [conGiorno] aggiunge il giorno sotto l'ora, per i «Prossimi»
 * @returns {Element} voce di elenco
 */
export function schedaAppuntamento(appuntamento, conGiorno = false) {
    const stato = statoVisibile(appuntamento);
    const link = el('a', null, 'appuntamento');
    link.href = '/richieste/' + encodeURIComponent(appuntamento.richiestaId) + '?da=calendario';
    link.dataset.tipo = appuntamento.ruolo === 'RICHIEDENTE' ? 'richieste' : 'erogare';
    if (stato.chiave !== 'confermato') link.dataset.provvisorio = '';

    const quando = el('span', null, 'appuntamento-quando');
    quando.append(el('b', appuntamento.ora));
    if (conGiorno) quando.append(el('span', giornoBreve(appuntamento.giorno)));

    const testo = el('span', null, 'appuntamento-testo');
    if (appuntamento.ruolo === 'RICHIEDENTE') testo.append(el('span', 'Richiesta inviata da te', 'appuntamento-tua'));
    testo.append(el('strong', appuntamento.misura));
    const inPresenza = appuntamento.modalita === 'IN_PRESENZA';
    testo.append(inPresenza ? riga('pin', appuntamento.luogo || 'In presenza') : riga('video', 'A distanza'));
    testo.append(...righePersone(appuntamento));
    const etichetta = el('span', stato.testo, 'status-label');
    etichetta.dataset.statoAppuntamento = stato.chiave;
    testo.append(etichetta);

    link.append(quando, testo);
    const voce = el('li');
    voce.append(link);
    return voce;
}

function elenco(appuntamenti, conGiorno, vuoto) {
    if (!appuntamenti.length) return el('p', vuoto, 'agenda-vuota');
    const lista = el('ol', null, 'agenda-elenco');
    lista.append(...appuntamenti.map(appuntamento => schedaAppuntamento(appuntamento, conGiorno)));
    return lista;
}

function evento(appuntamento) {
    const nodo = el('span', null, 'evento');
    nodo.dataset.tipo = appuntamento.ruolo === 'RICHIEDENTE' ? 'richieste' : 'erogare';
    if (appuntamento.stato !== 'CONFERMATO') nodo.dataset.provvisorio = '';
    nodo.append(el('b', appuntamento.ora), el('span', appuntamento.misura));
    return nodo;
}

/** {@return se i due periodi sono lo stesso} */
const stessoPeriodo = (a, b) => Boolean(a && b) && a.dal === b.dal && a.al === b.al;

/** {@return gli appuntamenti raggruppati per giorno, nell'ordine in cui arrivano} */
function perGiornoDi(appuntamenti) {
    const gruppi = new Map();
    for (const appuntamento of appuntamenti) {
        const gruppo = gruppi.get(appuntamento.giorno);
        if (gruppo) gruppo.push(appuntamento);
        else gruppi.set(appuntamento.giorno, [appuntamento]);
    }
    return gruppi;
}

const quanti = n => {
    if (n === 0) return 'nessun appuntamento';
    return n === 1 ? '1 appuntamento' : n + ' appuntamenti';
};

/**
 * Sezione «Calendario»: legge gli appuntamenti del mese mostrato e li rilegge quando il server segnala una richiesta
 * cambiata. Le dipendenze si sostituiscono nei test.
 */
export class CalendarioAppuntamenti {
    #radice;
    #leggi;
    #oggi;
    #telefono;
    #scelto;
    #filtro = 'tutti';
    #espanso = false;
    #appuntamenti = [];
    #letto = null;
    #letture = new LetturaRecente();
    #inCorso = null;
    #nonLetto = false;
    #fallito = null;

    /**
     * @param {Element} radice elemento {@code [data-calendario]} della sezione
     * @param {object} [dipendenze]
     * @param {(url: string, opzioni?: object) => Promise<object[]>} [dipendenze.leggi] chiamata all'API
     * @param {() => string} [dipendenze.oggi] giorno di oggi a Roma
     * @param {{matches: boolean, addEventListener?: Function}} [dipendenze.telefono] larghezza del telefono
     */
    constructor(radice, { leggi = api, oggi = oggiARoma, telefono = globalThis.matchMedia?.(SCHERMO_TELEFONO) } = {}) {
        this.#radice = radice;
        this.#leggi = leggi;
        this.#oggi = oggi;
        this.#telefono = telefono ?? { matches: false };
        this.#scelto = oggi();
        this.#collega();
    }

    /** {@return il giorno scelto} */
    get scelto() { return this.#scelto; }

    /** {@return se si vede una sola settimana} */
    get settimana() { return this.#telefono.matches && !this.#espanso; }

    #parte(nome) {
        return this.#radice.querySelector('[data-calendario-' + nome + ']');
    }

    #collega() {
        this.#parte('oggi')?.addEventListener('click', () => this.scegli(this.#oggi()));
        for (const freccia of this.#radice.querySelectorAll('[data-calendario-sposta]')) {
            freccia.addEventListener('click', () => this.sposta(Number(freccia.dataset.calendarioSposta)));
        }
        this.#parte('espandi')?.addEventListener('click', () => this.espandi(!this.#espanso));
        for (const pillola of this.#radice.querySelectorAll('[data-filtro]')) {
            pillola.addEventListener('click', () => this.filtra(pillola.dataset.filtro));
        }
        this.#parte('giorni')?.addEventListener('keydown', evento => this.#tasto(evento));
        this.#telefono.addEventListener?.('change', () => this.disegna());
    }

    /**
     * Sceglie un giorno; se è di un altro mese, mostra quel mese e ne legge gli appuntamenti.
     *
     * @param {string} giorno giorno da scegliere
     * @param {boolean} [fuoco] porta il fuoco sul giorno scelto, per la tastiera
     */
    scegli(giorno, fuoco = false) {
        this.#scelto = giorno;
        this.disegna();
        if (fuoco) this.#parte('giorni')?.querySelector('[aria-pressed="true"]')?.focus();
        return this.#leggiSeServe();
    }

    /** Frecce della testata: una settimana sul telefono, altrimenti un mese, con oggi se cade in quel mese. */
    sposta(verso) {
        if (this.settimana) return this.scegli(spostaGiorni(this.#scelto, 7 * verso));
        const mese = spostaMesi(inizioMese(this.#scelto), verso);
        const oggi = this.#oggi();
        return this.scegli(inizioMese(oggi) === mese ? oggi : mese);
    }

    /** Apre o chiude il mese intero sul telefono. */
    espandi(aperto) {
        this.#espanso = aperto;
        this.disegna();
    }

    /** Mostra solo gli appuntamenti da erogare, solo quelli delle richieste inviate, o tutti. */
    filtra(filtro) {
        this.#filtro = filtro in FILTRI ? filtro : 'tutti';
        this.disegna();
    }

    /**
     * Rilegge gli appuntamenti del mese mostrato.
     *
     * @param {{automatica?: boolean, rilancia?: boolean}} [opzioni] con {@code automatica} la lettura segue un segnale
     *     del server; con {@code rilancia} un errore, dopo essere stato mostrato, torna a chi chiama
     */
    async aggiorna({ automatica = false, rilancia } = {}) {
        const periodo = periodoDelMese(this.#scelto);
        const lettura = this.#letture.avvia();
        this.#inCorso = periodo;
        const tabella = this.#parte('giorni');
        tabella?.setAttribute('aria-busy', 'true');
        let errore = null;
        try {
            const righe = await this.#leggi(PERCORSO + '?dal=' + periodo.dal + '&al=' + periodo.al,
                { condividi: false, automatica, signal: lettura.signal });
            if (!lettura.attuale()) return;
            this.#appuntamenti = (Array.isArray(righe) ? righe : []).map(conGiornoEOra);
            this.#letto = periodo;
            this.#nonLetto = false;
            this.#fallito = null;
            this.#esito('');
        } catch (causa) {
            if (!lettura.attuale()) return;
            this.#meseNonLetto(periodo, causa, rilancia);
            errore = causa;
        } finally {
            if (lettura.attuale()) this.#fineLettura();
        }
        this.disegna();
        if (errore && rilancia) throw errore;
    }

    /** L'avviso vale per il mese non letto; una sessione scaduta invece vale per tutti i mesi. */
    #meseNonLetto(periodo, causa, rilancia) {
        this.#nonLetto = true;
        this.#fallito = causa?.stato === 401 ? null : periodo;
        // Chi chiede di rilanciare l'errore lo registra da sé.
        if (!rilancia) registraErrore('Calendario degli appuntamenti non disponibile', causa);
        this.#esito(causa?.stato === 401 ? causa.message : NON_LETTI);
    }

    #fineLettura() {
        this.#inCorso = null;
        this.#parte('giorni')?.removeAttribute('aria-busy');
    }

    /** {@return se gli appuntamenti letti sono quelli del mese mostrato} */
    #pronto() {
        return stessoPeriodo(this.#letto, periodoDelMese(this.#scelto));
    }

    /**
     * Legge il mese mostrato se non è già letto; l'avviso di una lettura fallita resta solo sul suo mese. Tornando a un
     * mese letto mentre se ne legge un altro, quella lettura non vale più: la sua risposta sostituirebbe gli
     * appuntamenti mostrati con quelli di un altro periodo.
     */
    #leggiSeServe() {
        if (this.#fallito && !stessoPeriodo(this.#fallito, periodoDelMese(this.#scelto))) {
            this.#fallito = null;
            this.#esito('');
        }
        if (this.#pronto()) {
            if (this.#inCorso && !stessoPeriodo(this.#inCorso, this.#letto)) {
                this.#letture.annulla();
                this.#fineLettura();
            }
            return Promise.resolve();
        }
        this.#nonLetto = false;
        return this.aggiorna();
    }

    #esito(testo) {
        const esito = this.#parte('esito');
        if (esito) esito.textContent = testo;
    }

    /**
     * Disegna testata, griglia e agenda. Finché il mese mostrato non è letto, giorni e agenda restano vuoti: gli
     * appuntamenti di un altro periodo direbbero «nessun appuntamento» dove forse ce ne sono.
     */
    disegna() {
        const visibili = this.#pronto() ? filtrati(this.#appuntamenti, this.#filtro) : [];
        const perGiorno = perGiornoDi(visibili);
        this.#radice.dataset.vista = this.#espanso ? 'mese' : 'settimana';
        this.#testata();
        this.#griglia(perGiorno);
        this.#agenda(visibili, perGiorno);
    }

    #testata() {
        const titolo = this.#parte('mese');
        if (titolo) titolo.textContent = nomeMese(this.#scelto);
        const [indietro, avanti] = this.settimana ? ['Settimana precedente', 'Settimana successiva']
            : ['Mese precedente', 'Mese successivo'];
        for (const freccia of this.#radice.querySelectorAll('[data-calendario-sposta]')) {
            freccia.setAttribute('aria-label', Number(freccia.dataset.calendarioSposta) > 0 ? avanti : indietro);
        }
        const espandi = this.#parte('espandi');
        if (espandi) {
            espandi.setAttribute('aria-expanded', String(this.#espanso));
            const testo = espandi.querySelector('span') ?? espandi;
            testo.textContent = this.#espanso ? 'Mostra solo la settimana' : 'Mostra tutto il mese';
        }
        this.#conteggi();
    }

    /** Conteggi delle pillole della OPT: gli appuntamenti del mese mostrato da oggi in poi, non quelli già passati. */
    #conteggi() {
        const daContare = ancoraDaVenire(this.#appuntamenti, this.#scelto.slice(0, 7), this.#oggi());
        for (const pillola of this.#radice.querySelectorAll('[data-filtro]')) {
            pillola.setAttribute('aria-pressed', String(pillola.dataset.filtro === this.#filtro));
            const conteggio = pillola.querySelector('b');
            if (conteggio) conteggio.textContent = String(filtrati(daContare, pillola.dataset.filtro).length);
        }
    }

    /**
     * Ridisegna i giorni. Se il fuoco era su un giorno, torna sullo stesso giorno, o su quello scelto se il giorno non
     * c'è più: altrimenti il nodo rimosso lo porterebbe fuori dalla griglia, lontano dalle frecce.
     */
    #griglia(perGiorno) {
        const corpo = this.#parte('giorni')?.querySelector('tbody');
        if (!corpo) return;
        const attivo = globalThis.document?.activeElement;
        const conFuoco = attivo && corpo.contains(attivo) ? attivo.dataset?.giorno : null;
        const oggi = this.#oggi();
        const mese = this.#scelto.slice(0, 7);
        corpo.replaceChildren(...settimaneDelMese(this.#scelto).map(settimana => {
            const tr = el('tr', null, settimana.includes(this.#scelto) ? 'settimana-scelta' : '');
            tr.append(...settimana.map(giorno => {
                const td = el('td');
                td.append(this.#casella(giorno, perGiorno.get(giorno) ?? [], { oggi, mese }));
                return td;
            }));
            return tr;
        }));
        if (conFuoco) {
            (corpo.querySelector('[data-giorno="' + conFuoco + '"]')
                ?? corpo.querySelector('[aria-pressed="true"]'))?.focus();
        }
    }

    #casella(giorno, delGiorno, { oggi, mese }) {
        const scelto = giorno === this.#scelto;
        const pulsante = el('button', null, 'calendario-giorno');
        pulsante.type = 'button';
        pulsante.dataset.giorno = giorno;
        pulsante.tabIndex = scelto ? 0 : -1;
        pulsante.setAttribute('aria-pressed', String(scelto));
        pulsante.setAttribute('aria-label', nomeGiorno(giorno) + ', ' + quanti(delGiorno.length));
        if (giorno === oggi) pulsante.setAttribute('aria-current', 'date');
        if (!giorno.startsWith(mese)) pulsante.classList.add('fuori-mese');
        else if (giorno < oggi) pulsante.classList.add('passato');

        const eventi = el('span', null, 'calendario-eventi');
        eventi.setAttribute('aria-hidden', 'true');
        eventi.append(...delGiorno.slice(0, EVENTI_PER_GIORNO).map(evento));
        const altri = delGiorno.length - EVENTI_PER_GIORNO;
        if (altri > 0) eventi.append(el('span', '+' + altri, 'evento-altri'));
        const numero = el('span', String(Number(giorno.slice(8))), 'calendario-numero');
        numero.setAttribute('aria-hidden', 'true');
        pulsante.append(numero, eventi);
        pulsante.addEventListener('click', () => this.scegli(giorno));
        return pulsante;
    }

    #agenda(visibili, perGiorno) {
        const titolo = this.#parte('titolo-giorno');
        if (titolo) {
            titolo.replaceChildren(maiuscola(nomeGiorno(this.#scelto)));
            if (this.#scelto === this.#oggi()) titolo.append(' ', el('span', 'Oggi', 'agenda-oggi'));
        }
        const [nelGiorno, dopo] = this.#vuoti();
        this.#parte('giorno')?.replaceChildren(elenco(perGiorno.get(this.#scelto) ?? [], false, nelGiorno));
        const prossimi = visibili.filter(appuntamento => appuntamento.giorno > this.#scelto).slice(0, PROSSIMI);
        this.#parte('prossimi')?.replaceChildren(elenco(prossimi, true, dopo));
    }

    /** {@return i testi delle liste vuote: lettura in corso, non riuscita, oppure davvero nessun appuntamento} */
    #vuoti() {
        if (this.#pronto()) return [NESSUNO_NEL_GIORNO, NESSUNO_DOPO];
        const testo = this.#nonLetto ? 'Appuntamenti non disponibili.' : 'Lettura degli appuntamenti…';
        return [testo, testo];
    }

    /** Frecce, Inizio, Fine e Pagina su/giù spostano il giorno scelto, come in un calendario da tastiera. */
    #tasto(evento) {
        const giorno = evento.target?.dataset?.giorno;
        if (!giorno) return;
        const spostamenti = {
            ArrowLeft: () => spostaGiorni(giorno, -1),
            ArrowRight: () => spostaGiorni(giorno, 1),
            ArrowUp: () => spostaGiorni(giorno, -7),
            ArrowDown: () => spostaGiorni(giorno, 7),
            Home: () => spostaGiorni(giorno, -giornoDellaSettimana(giorno)),
            End: () => spostaGiorni(giorno, 6 - giornoDellaSettimana(giorno)),
            PageUp: () => spostaMesi(giorno, -1),
            PageDown: () => spostaMesi(giorno, 1)
        };
        const nuovo = spostamenti[evento.key]?.();
        if (!nuovo) return;
        evento.preventDefault();
        void this.scegli(nuovo, true);
    }
}

/**
 * Avvia la sezione «Calendario» della dashboard, se c'è, e la iscrive agli aggiornamenti delle richieste, che fanno
 * anche la prima lettura quando sono pronti.
 */
export function avviaCalendario(documento = document) {
    const radice = documento.querySelector('[data-calendario]');
    if (!radice) return;
    const calendario = new CalendarioAppuntamenti(radice);
    calendario.disegna();
    iscrivi('richieste', ({ automatica, rilancia }) => calendario.aggiorna({ automatica, rilancia }),
        { primaLettura: true });
}
