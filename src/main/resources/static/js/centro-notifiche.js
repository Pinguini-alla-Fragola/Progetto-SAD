import { api } from './area-client.js';
import { caricaComuni } from './catalogo-condiviso.js';
import { inSerie, numeroMostrato, quandoTornaVisibile } from './contatori.js';
import { el, elSvg } from './dom.js';
import { formattaDataOra } from './formato-data.js';
import { collegaPannelloTestata } from './pannello-testata.js';
import { registraErrore } from './registro-errori.js';

/**
 * API del centro notifiche (#383): GET elenca dalla più recente (categoria, nonLette, pagina, dimensione),
 * GET /non-lette conta, POST /{id}/lettura segna una notifica, POST /lettura (categoria, fino) segna le altre.
 */
export const API_NOTIFICHE = '/api/notifiche';
const PER_PAGINA = 20;

/** Come chi riceve la notifica legge ciascun tipo. */
const TITOLI = Object.freeze({
    RICHIESTA_DISPONIBILITA: 'Nuova richiesta di disponibilità',
    CONTATTO_RITIRATO: 'Richiesta di disponibilità ritirata',
    RISPOSTA_DISPONIBILE: 'Erogatore disponibile',
    RISPOSTA_NON_DISPONIBILE: 'Erogatore non disponibile',
    RICHIESTA_ANNULLATA: 'Richiesta annullata',
    RICHIESTA_RIFIUTATA: 'Richiesta rifiutata',
    ACCORDO_CONFERMATO: 'Accordo confermato',
    COMUNICAZIONE_RICEVUTA: 'Nuova comunicazione del Banco',
    PROMEMORIA_RICEVUTO: 'Nuovo promemoria del Banco',
    SCHEDE_TRIMESTRE_COMPLETE: 'Schede del trimestre complete'
});

/** Vista della dashboard a cui riporta la pratica aperta da una notifica; il Banco torna sempre alla coda. */
const RITORNI = Object.freeze({ RICHIESTA_RIFIUTATA: 'mie', RICHIESTA_ANNULLATA: 'avvisi' });

/** {@return titolo della notifica} */
export function titoloNotifica(notifica) {
    return TITOLI[notifica.tipo] ?? 'Notifica';
}

/**
 * Pagina che la notifica apre: il contatto per l'erogatore interpellato, altrimenti la pratica, la sezione delle
 * comunicazioni o quella del monitoraggio della dashboard.
 *
 * @param {object} notifica notifica del server
 * @param {string} area area dell'account: banco, opt o operatore
 */
export function indirizzoNotifica(notifica, area) {
    if (notifica.contattoId) return '/richieste/contatti/' + encodeURIComponent(notifica.contattoId);
    if (notifica.richiestaId) {
        const ritorno = area === 'banco' ? 'coda' : RITORNI[notifica.tipo];
        return '/richieste/' + encodeURIComponent(notifica.richiestaId) + (ritorno ? '?da=' + ritorno : '');
    }
    return `/${area}/dashboard#${notifica.comunicazioneId ? 'comunicazioni' : 'rendicontazione'}`;
}

/**
 * Seconda riga della notifica: misura e comune della pratica o trimestre delle schede. Le notifiche portano solo
 * riferimenti, mai dati degli assistiti né testi delle comunicazioni.
 *
 * @param {object} notifica notifica del server
 * @param {Map<string, string>} comuni nomi dei comuni per codice
 */
export function dettaglioNotifica(notifica, comuni = new Map()) {
    if (notifica.trimestre) return `${notifica.trimestre}° trimestre ${notifica.anno}`;
    const comune = notifica.comuneCodice && (comuni.get(notifica.comuneCodice) ?? notifica.comuneCodice);
    return [notifica.nomeMisura, comune].filter(Boolean).join(' · ');
}

/** {@return nome accessibile della campanella, con le non lette} */
export function testoCampanella(nonLette) {
    if (!nonLette) return 'Notifiche';
    return nonLette === 1 ? 'Notifiche, 1 non letta' : `Notifiche, ${nonLette} non lette`;
}

function testoNuove(numero) {
    return numero === 1 ? 'Hai 1 nuova notifica.' : `Hai ${numero} nuove notifiche.`;
}

function testoLette(numero) {
    if (!numero) return 'Nessuna notifica da segnare come letta.';
    return numero === 1 ? '1 notifica segnata come letta.' : `${numero} notifiche segnate come lette.`;
}

/** Clic che apre il collegamento nella stessa scheda, senza tasti che lo mandino altrove. */
function clicSemplice(evento) {
    return evento.button === 0 && !(evento.metaKey || evento.ctrlKey || evento.shiftKey || evento.altKey);
}

function icona(nome) {
    const svg = elSvg('svg', { class: 'icon', 'aria-hidden': 'true' });
    svg.append(elSvg('use', { href: '/img/icons.svg#' + nome }));
    return svg;
}

/** {@return indirizzo di una pagina dell'elenco con i filtri scelti} */
export function indirizzoPagina({ categoria, soloNonLette }, numero) {
    const parametri = new URLSearchParams({ pagina: String(numero), dimensione: String(PER_PAGINA) });
    if (categoria) parametri.set('categoria', categoria);
    if (soloNonLette) parametri.set('nonLette', 'true');
    return API_NOTIFICHE + '?' + parametri;
}

/** {@return motivo di un errore: il testo del server per una risposta HTTP, altrimenti la connessione} */
export function motivoErrore(causa) {
    return causa?.stato ? causa.message : 'Controlla la connessione e riprova.';
}

/** {@return testo dell'elenco vuoto per i filtri scelti} */
export function testoVuoto({ categoria, etichetta, soloNonLette }) {
    const quali = soloNonLette ? 'Nessuna notifica non letta' : 'Nessuna notifica';
    return categoria && etichetta ? `${quali} in ${etichetta}.` : `${quali}.`;
}

/**
 * Riga dell'elenco: titolo, dettaglio e orario di Roma in un collegamento; se la notifica non è letta, il punto, il
 * testo per i lettori di schermo e il pulsante «Segna come letta».
 *
 * @param {object} notifica notifica del server
 * @param {{area: string, comuni: Map<string, string>, apri: Function, segna: Function}} contesto area dell'account,
 *        nomi dei comuni e azioni su clic del collegamento e del pulsante
 */
export function rigaNotifica(notifica, { area, comuni, apri, segna }) {
    const voce = el('li', null, 'notifica');
    const letta = Boolean(notifica.lettaIl);
    voce.dataset.letta = String(letta);
    const collegamento = el('a', null, 'notifica-apri');
    collegamento.href = indirizzoNotifica(notifica, area);
    const titolo = el('span', titoloNotifica(notifica), 'notifica-titolo');
    if (!letta) titolo.append(el('span', ', non letta', 'sr-only'));
    collegamento.append(titolo);
    const dettaglio = dettaglioNotifica(notifica, comuni);
    if (dettaglio) collegamento.append(el('span', dettaglio, 'notifica-dettaglio'));
    const quando = el('time', formattaDataOra(notifica.registrataIl), 'notifica-quando');
    quando.dateTime = notifica.registrataIl;
    collegamento.append(quando);
    collegamento.addEventListener('click', evento => apri(notifica, collegamento, evento));
    voce.append(collegamento);
    if (letta) return voce;
    const pulsante = el('button', null, 'notifica-leggi');
    pulsante.type = 'button';
    pulsante.title = 'Segna come letta';
    pulsante.append(icona('check'),
        el('span', `Segna come letta: ${titoloNotifica(notifica)} del ${quando.textContent}`, 'sr-only'));
    pulsante.addEventListener('click', () => segna(notifica, voce, collegamento, pulsante));
    voce.append(pulsante);
    return voce;
}

/**
 * Campanella della testata e suo pannello (#384). Il contatore si rilegge all'apertura della pagina, al ritorno sulla
 * scheda, all'apertura del pannello e dopo ogni lettura; l'elenco si legge quando il pannello si apre e quando
 * cambiano i filtri. Aprire una notifica non letta la segna come letta.
 */
class CentroNotifiche {
    nonLette = null;
    mostrate = [];
    totale = 0;
    pagina = 0;
    letturaElenco = 0;
    aperto = false;
    nomiComuni = null;

    constructor(pannello, doc, leggi, finestra) {
        this.pannello = pannello;
        this.doc = doc;
        this.leggi = leggi;
        this.finestra = finestra;
        this.area = pannello.dataset.area;
        this.parti = {
            pulsante: doc.querySelector('[data-campanella]'),
            contatore: doc.querySelector('[data-campanella] [data-contatore]'),
            annuncio: doc.querySelector('[data-annuncio-notifiche]'),
            titolo: doc.getElementById('centro-notifiche-titolo'),
            tutte: pannello.querySelector('[data-tutte-lette]'),
            filtri: pannello.querySelector('[data-filtri]'),
            solo: pannello.querySelector('[data-solo-non-lette]'),
            stato: pannello.querySelector('[data-stato-notifiche]'),
            riprova: pannello.querySelector('[data-riprova]'),
            elenco: pannello.querySelector('[data-elenco-notifiche]'),
            altre: pannello.querySelector('[data-altre-notifiche]')
        };
        this.aggiornaContatore = inSerie(async () => {
            const { nonLette } = await leggi(API_NOTIFICHE + '/non-lette');
            this.mostraContatore(nonLette);
        }, 'Contatore delle notifiche non disponibile');
        this.azioniRiga = {
            area: this.area,
            apri: (notifica, collegamento, evento) => this.apri(notifica, collegamento, evento),
            segna: (notifica, voce, collegamento, pulsante) => this.segnaDaPulsante(notifica, voce, collegamento, pulsante)
        };
    }

    collega() {
        const { parti } = this;
        collegaPannelloTestata(this.pannello, this.finestra);
        this.pannello.addEventListener('toggle', evento => {
            this.aperto = evento.newState === 'open';
            if (!this.aperto) return;
            void this.aggiornaContatore();
            void this.carica(0);
        });
        parti.filtri.addEventListener('change', () => this.carica(0));
        // Sul telefono i filtri scorrono in una riga: quello raggiunto da tastiera entra in vista.
        parti.filtri.addEventListener('focusin', evento =>
            evento.target.closest('label')?.scrollIntoView({ block: 'nearest', inline: 'nearest' }));
        parti.solo.addEventListener('change', () => this.carica(0));
        parti.riprova.addEventListener('click', () => this.carica(0));
        parti.altre.addEventListener('click', () => {
            if (parti.altre.getAttribute('aria-disabled') !== 'true') void this.carica(this.pagina + 1);
        });
        parti.tutte.addEventListener('click', () => this.segnaTutte());
        this.doc.addEventListener('comunicazioni:ricezione-confermata', this.aggiornaContatore);
        quandoTornaVisibile(() => {
            void this.aggiornaContatore();
            if (this.aperto) void this.carica(0);
        }, this.doc);
        void this.aggiornaContatore();
    }

    annuncia(testo) {
        this.parti.annuncio.textContent = testo;
    }

    mostraContatore(numero) {
        const { parti } = this;
        const precedente = this.nonLette;
        this.nonLette = numero;
        parti.contatore.hidden = !numero;
        parti.contatore.textContent = numero ? numeroMostrato(numero) : '';
        parti.pulsante.setAttribute('aria-label', testoCampanella(numero));
        this.aggiornaSegnaTutte();
        if (precedente !== null && numero > precedente) this.annuncia(testoNuove(numero - precedente));
    }

    /**
     * «Segna tutte come lette» compare solo se il filtro scelto può avere notifiche non lette: con una categoria,
     * se l'elenco ne mostra almeno una o non è ancora caricato tutto.
     */
    aggiornaSegnaTutte() {
        const possibili = !this.filtro().categoria || this.mostrate.length < this.totale
            || this.mostrate.some(notifica => !notifica.lettaIl);
        this.parti.tutte.hidden = !this.nonLette || !this.mostrate.length || !possibili;
    }

    filtro() {
        const scelta = this.parti.filtri.querySelector('input:checked');
        return {
            categoria: scelta?.value ?? '',
            etichetta: scelta?.nextElementSibling?.textContent ?? '',
            soloNonLette: this.parti.solo.checked
        };
    }

    /** Nomi dei comuni, letti una volta e solo quando qualche notifica ha un comune. */
    leggiComuni(notifiche) {
        if (!this.nomiComuni && !notifiche.some(notifica => notifica.comuneCodice)) return new Map();
        this.nomiComuni ??= caricaComuni(this.leggi).then(
            elenco => new Map(elenco.map(comune => [comune.codice, comune.nome])),
            causa => {
                this.nomiComuni = null;
                registraErrore('Nomi dei comuni non disponibili', causa);
                return new Map();
            });
        return this.nomiComuni;
    }

    /** Legge una pagina; vale solo l'ultima lettura partita, così un filtro cambiato in fretta non mescola gli elenchi. */
    async carica(numero) {
        const lettura = ++this.letturaElenco;
        this.mostraAttesa(numero);
        try {
            const risposta = await this.leggi(indirizzoPagina(this.filtro(), numero));
            const comuni = await this.leggiComuni(risposta.elementi);
            if (lettura === this.letturaElenco) this.mostraPagina(risposta, comuni, numero);
        } catch (causa) {
            if (lettura === this.letturaElenco) this.mostraErrore(causa);
        }
    }

    mostraAttesa(numero) {
        if (numero > 0) {
            this.parti.altre.setAttribute('aria-disabled', 'true');
            return;
        }
        this.parti.elenco.setAttribute('aria-busy', 'true');
        if (!this.mostrate.length) this.parti.stato.textContent = 'Caricamento delle notifiche…';
    }

    mostraPagina({ elementi, totale }, comuni, numero) {
        const { parti } = this;
        this.pagina = numero;
        this.totale = totale;
        this.mostrate = numero === 0 ? elementi : this.mostrate.concat(elementi);
        const righe = elementi.map(notifica => rigaNotifica(notifica, { ...this.azioniRiga, comuni }));
        if (numero === 0) parti.elenco.replaceChildren(...righe);
        else parti.elenco.append(...righe);
        parti.elenco.removeAttribute('aria-busy');
        parti.altre.removeAttribute('aria-disabled');
        parti.altre.hidden = this.mostrate.length >= totale;
        parti.riprova.hidden = true;
        this.aggiornaSegnaTutte();
        parti.stato.textContent = this.mostrate.length ? '' : testoVuoto(this.filtro());
        if (!this.mostrate.length) this.annuncia(parti.stato.textContent);
        // Dopo «Mostra altre» il focus va alla prima notifica aggiunta, perché il pulsante può sparire.
        if (numero > 0) righe[0]?.querySelector('a')?.focus();
    }

    mostraErrore(causa) {
        const { parti } = this;
        registraErrore('Notifiche non disponibili', causa);
        parti.elenco.removeAttribute('aria-busy');
        parti.altre.removeAttribute('aria-disabled');
        parti.stato.textContent = 'Non è stato possibile caricare le notifiche. ' + motivoErrore(causa);
        parti.riprova.hidden = false;
        this.annuncia(parti.stato.textContent);
    }

    async segnaLetta(notifica) {
        try {
            await this.leggi(`${API_NOTIFICHE}/${encodeURIComponent(notifica.id)}/lettura`, { method: 'POST' });
        } catch (causa) {
            // Una notifica che non c'è più non resta da leggere.
            if (causa.stato !== 404) throw causa;
        }
        notifica.lettaIl ??= new Date().toISOString();
        void this.aggiornaContatore();
    }

    /** Prima si registra la lettura, poi si apre la pagina: la richiesta non si perde con la navigazione. */
    apri(notifica, collegamento, evento) {
        if (notifica.lettaIl || !clicSemplice(evento)) return;
        evento.preventDefault();
        void this.segnaLetta(notifica)
            .catch(causa => registraErrore('Lettura della notifica non registrata', causa))
            .finally(() => this.finestra.location.assign(collegamento.href));
    }

    /** aria-disabled e non disabled: un pulsante disabilitato perderebbe il focus durante la lettura. */
    async segnaDaPulsante(notifica, voce, collegamento, pulsante) {
        if (pulsante.getAttribute('aria-disabled') === 'true') return;
        pulsante.setAttribute('aria-disabled', 'true');
        try {
            await this.segnaLetta(notifica);
            voce.dataset.letta = 'true';
            collegamento.querySelector('.sr-only')?.remove();
            pulsante.remove();
            collegamento.focus();
        } catch (causa) {
            pulsante.removeAttribute('aria-disabled');
            this.annuncia('Notifica non segnata come letta. ' + motivoErrore(causa));
        }
    }

    /** Segna le notifiche del filtro scelto fino alla più recente mostrata: una arrivata dopo resta da leggere. */
    async segnaTutte() {
        if (!this.mostrate.length) return;
        const { categoria } = this.filtro();
        const parametri = new URLSearchParams({ fino: this.mostrate[0].registrataIl });
        if (categoria) parametri.set('categoria', categoria);
        try {
            const { lette } = await this.leggi(`${API_NOTIFICHE}/lettura?${parametri}`, { method: 'POST' });
            this.annuncia(testoLette(lette));
            await Promise.all([this.aggiornaContatore(), this.carica(0)]);
            if (!this.pannello.contains(this.doc.activeElement)) this.parti.titolo.focus();
        } catch (causa) {
            this.annuncia('Notifiche non segnate come lette. ' + motivoErrore(causa));
        }
    }
}

/**
 * Collega la campanella della testata al suo pannello. Le pagine senza campanella, come quelle prima dell'accesso,
 * restano come sono.
 *
 * @param {Document} doc pagina con la campanella
 * @param {{leggi?: typeof api, finestra?: Window}} dipendenze chiamate al server e finestra, sostituibili nei test
 * @returns {CentroNotifiche | null} centro collegato, con area e aggiornaContatore
 */
export function collegaCentroNotifiche(doc = document, { leggi = api, finestra = window } = {}) {
    const pannello = doc.getElementById('centro-notifiche');
    if (!pannello) return null;
    const centro = new CentroNotifiche(pannello, doc, leggi, finestra);
    centro.collega();
    return centro;
}
