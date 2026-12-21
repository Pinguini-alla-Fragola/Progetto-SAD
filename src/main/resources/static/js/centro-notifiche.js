import { indirizzoComunicazione } from './apertura-comunicazione.js';
import { iscrivi } from './aggiornamenti.js';
import { api } from './area-client.js';
import { caricaComuni } from './catalogo-condiviso.js';
import { inSerie, numeroMostrato } from './contatori.js';
import { el, icona } from './dom.js';
import { EVENTO_AZIONI_ASSISTENTI } from './eventi-area.js';
import { delGiorno, formattaDataOra, formattaOra } from './formato-data.js';
import { LetturaRecente } from './lettura-recente.js';
import { collegaPannelloTestata } from './pannello-testata.js';
import { registraErrore } from './registro-errori.js';
import { messaggioErrore, mostraAttesa as attesaNelNodo, mostraEsito } from './esiti-form.js';

/**
 * API del centro notifiche (#383): GET elenca dalla più recente (categoria, nonLette, pagina, dimensione),
 * GET /non-lette conta, POST /{id}/lettura segna una notifica, POST /lettura (categoria, fino) segna le altre.
 */
export const API_NOTIFICHE = '/api/notifiche';
const PER_PAGINA = 20;
/** Notifiche che il server dà al massimo in una sola risposta. */
const MASSIMO_PER_LETTURA = 100;
// L'elenco non si unisce a una lettura uguale già in corso: partita prima di una lettura, mostrerebbe la notifica
// ancora da leggere.
const LETTURA_ELENCO = Object.freeze({ condividi: false });

/** Come chi riceve la notifica legge ciascun tipo. */
const TITOLI = Object.freeze({
    RICHIESTA_DISPONIBILITA: 'Nuova richiesta di disponibilità',
    CONTATTO_RITIRATO: 'Richiesta di disponibilità ritirata',
    RISPOSTA_DISPONIBILE: 'Erogatore disponibile',
    RISPOSTA_NON_DISPONIBILE: 'Erogatore non disponibile',
    RICHIESTA_ANNULLATA: 'Richiesta annullata',
    RICHIESTA_RIFIUTATA: 'Richiesta rifiutata',
    PROPOSTA_APPUNTAMENTO: 'Nuova proposta di appuntamento',
    PROPOSTA_ACCETTATA: 'Proposta di appuntamento accettata',
    ACCORDO_CONFERMATO: 'Accordo confermato',
    COMUNICAZIONE_RICEVUTA: 'Nuova comunicazione del Banco',
    PROMEMORIA_RICEVUTO: 'Nuovo promemoria del Banco',
    SCHEDE_TRIMESTRE_COMPLETE: 'Schede del trimestre complete',
    SCHEDE_TRIMESTRE_RIAPERTO: 'Nuove schede operatore da ricevere'
});

/** Vista della dashboard a cui riporta la pratica aperta da una notifica; il Banco torna sempre alla coda. */
const RITORNI = Object.freeze({
    RICHIESTA_RIFIUTATA: 'mie', RICHIESTA_ANNULLATA: 'avvisi',
    PROPOSTA_APPUNTAMENTO: 'assegnazioni', PROPOSTA_ACCETTATA: 'assegnazioni'
});

/** Tipo della notifica di un'azione preparata da un assistente AI, che si conferma o si annulla dalla notifica. */
export const TIPO_AZIONE_ASSISTENTE = 'AZIONE_ASSISTENTE';

/** {@return il testo con la prima lettera minuscola, per metterlo dopo «Da confermare:»} */
const minuscola = testo => (testo ? testo.charAt(0).toLocaleLowerCase('it-IT') + testo.slice(1) : '');

/**
 * {@return a che punto è l'azione di una notifica: «attesa» finché si può scegliere, poi «ESEGUITA», «NON_RIUSCITA»,
 * «ANNULLATA» o «scaduta»}
 *
 * @param {object} azione azione della notifica
 * @param {number} [adesso] istante attuale, in millisecondi
 */
export function statoAzione(azione, adesso = Date.now()) {
    if (azione.esito) return azione.esito;
    return Date.parse(azione.scadeIl) > adesso ? 'attesa' : 'scaduta';
}

/** Titolo della notifica di un'azione, per come è andata. */
const TITOLI_AZIONE = Object.freeze({
    attesa: azione => `Da confermare: ${minuscola(azione.etichetta)}`,
    ESEGUITA: azione => `Fatto: ${minuscola(azione.etichetta)}`,
    NON_RIUSCITA: azione => `Non riuscita: ${minuscola(azione.etichetta)}`,
    ANNULLATA: () => 'Annullata: non è cambiato nulla',
    scaduta: () => 'Scaduta: non è partita'
});

/**
 * {@return titolo della notifica}
 *
 * @param {object} notifica notifica del server
 * @param {number} [adesso] istante attuale, per le azioni che scadono
 */
export function titoloNotifica(notifica, adesso = Date.now()) {
    if (notifica.azione) return TITOLI_AZIONE[statoAzione(notifica.azione, adesso)]?.(notifica.azione) ?? 'Azione di un assistente';
    return TITOLI[notifica.tipo] ?? 'Notifica';
}

/**
 * Pagina che la notifica apre: il contatto per l'erogatore interpellato, altrimenti la pratica, la pagina della
 * comunicazione o del promemoria, o il monitoraggio della dashboard sul trimestre della notifica.
 *
 * @param {object} notifica notifica del server
 * @param {string} area area dell'account: banco, opt o operatore
 */
export function indirizzoNotifica(notifica, area) {
    if (notifica.azione) return '/assistenti/azioni/' + encodeURIComponent(notifica.azione.id);
    if (notifica.contattoId) return '/richieste/contatti/' + encodeURIComponent(notifica.contattoId);
    if (notifica.richiestaId) {
        const ritorno = area === 'banco' ? 'coda' : RITORNI[notifica.tipo];
        return '/richieste/' + encodeURIComponent(notifica.richiestaId) + (ritorno ? '?da=' + ritorno : '');
    }
    if (notifica.comunicazioneId) return indirizzoComunicazione(notifica.comunicazioneId);
    // Il monitoraggio si apre sul trimestre della notifica, non sull'ultimo concluso.
    const periodo = notifica.anno && notifica.trimestre
        ? '?' + new URLSearchParams({ anno: String(notifica.anno), trimestre: String(notifica.trimestre) }) : '';
    return `/${area}/dashboard${periodo}#rendicontazione`;
}

/**
 * Seconda riga della notifica: misura e comune della pratica o trimestre delle schede. Le notifiche portano solo
 * riferimenti, mai dati degli assistiti né testi delle comunicazioni.
 *
 * @param {object} notifica notifica del server
 * @param {Map<string, string>} comuni nomi dei comuni per codice
 */
export function dettaglioNotifica(notifica, comuni = new Map()) {
    if (notifica.azione) {
        const { riepilogo, assistente } = notifica.azione;
        const inizio = riepilogo ? riepilogo.trim() + (/[.!?]$/.test(riepilogo.trim()) ? ' ' : '. ') : '';
        return `${inizio}Preparata da ${assistente}.`;
    }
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

/** {@return indirizzo di una pagina dell'elenco con i filtri scelti} */
export function indirizzoPagina({ categoria, soloNonLette }, numero, dimensione = PER_PAGINA) {
    const parametri = new URLSearchParams({ pagina: String(numero), dimensione: String(dimensione) });
    if (categoria) parametri.set('categoria', categoria);
    if (soloNonLette) parametri.set('nonLette', 'true');
    return API_NOTIFICHE + '?' + parametri;
}

/** {@return motivo di un errore: il testo del server per una risposta HTTP, altrimenti la connessione} */
export function motivoErrore(causa) {
    return messaggioErrore(causa);
}

/** {@return testo dell'elenco vuoto per i filtri scelti} */
export function testoVuoto({ categoria, etichetta, soloNonLette }) {
    if (categoria === 'da_confermare') return 'Nessuna azione da confermare.';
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
export function rigaNotifica(notifica, contesto) {
    if (notifica.azione) return disegnaAzione(el('li'), notifica, contesto);
    const { area, comuni, apri, segna } = contesto;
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
        el('span', `Segna come letta: ${titoloNotifica(notifica)} ${delGiorno(quando.textContent)}`, 'sr-only'));
    pulsante.addEventListener('click', () => segna(notifica, voce, collegamento, pulsante));
    voce.append(pulsante);
    return voce;
}

/**
 * Riempie la riga della notifica di un'azione preparata da un assistente: titolo, dettaglio, ora e scadenza; finché si
 * può scegliere, «Conferma» e «Annulla», o «Completa e conferma» che apre la pagina dell'azione. Dopo la scelta o la
 * scadenza la stessa riga si ridisegna senza pulsanti.
 *
 * @param {HTMLElement} voce riga dell'elenco, vuota o già disegnata
 * @param {object} notifica notifica del server, con l'azione
 * @param {{area: string, apri: Function, decidi?: Function, adesso?: () => number}} contesto area dell'account,
 *        azioni su clic del collegamento e dei pulsanti, istante attuale
 */
export function disegnaAzione(voce, notifica, { area, apri, decidi, adesso = () => Date.now() }) {
    const { azione } = notifica;
    const istante = adesso();
    const stato = statoAzione(azione, istante);
    const attesa = stato === 'attesa';
    const letta = Boolean(notifica.lettaIl) || !attesa;
    voce.replaceChildren();
    voce.className = attesa ? 'notifica notifica-assistente' : 'notifica';
    voce.dataset.letta = String(letta);
    voce.dataset.azione = stato;
    const collegamento = el('a', null, 'notifica-apri');
    collegamento.href = indirizzoNotifica(notifica, area);
    const titolo = el('span', titoloNotifica(notifica, istante), 'notifica-titolo');
    if (!letta) titolo.append(el('span', ', non letta', 'sr-only'));
    const quando = el('time', formattaDataOra(notifica.registrataIl), 'notifica-quando');
    quando.dateTime = notifica.registrataIl;
    if (attesa) quando.append(' · ', el('span', `scade alle ${formattaOra(azione.scadeIl)}`, 'notifica-scade'));
    collegamento.append(titolo, el('span', dettaglioNotifica(notifica), 'notifica-dettaglio'), quando);
    collegamento.addEventListener('click', evento => apri(notifica, collegamento, evento));
    const comandi = el('div', null, 'notifica-comandi');
    if (attesa && azione.completa) {
        const completa = el('a', 'Completa e conferma', 'btn btn-secondary btn-sm');
        completa.href = collegamento.href;
        comandi.append(completa);
    } else if (attesa) {
        for (const [testo, passo, classe] of [['Conferma', 'conferma', 'btn btn-primary btn-sm'],
            ['Annulla', 'annullamento', 'btn btn-ghost btn-sm']]) {
            const pulsante = el('button', testo, classe);
            pulsante.type = 'button';
            pulsante.setAttribute('aria-label', `${testo}: ${minuscola(azione.etichetta)}`);
            pulsante.addEventListener('click', () => decidi?.(notifica, voce, passo, pulsante));
            comandi.append(pulsante);
        }
    }
    voce.append(collegamento, comandi);
    return voce;
}

/** {@return il testo da annunciare dopo una scelta sull'azione di una notifica} */
function testoScelta(passo, risposta) {
    if (passo === 'annullamento') return 'Annullata: non è cambiato nulla.';
    return risposta?.messaggio || 'Fatto.';
}

/**
 * Campanella della testata e suo pannello (#384). Il contatore si rilegge all'apertura della pagina, a ogni segnale
 * sulle notifiche (#441), all'apertura del pannello e dopo ogni lettura; l'elenco si legge quando il pannello si apre e
 * quando cambiano i filtri, e a pannello aperto si rilegge con i segnali. Aprire una notifica non letta la segna come
 * letta.
 */
class CentroNotifiche {
    nonLette = null;
    mostrate = [];
    totale = 0;
    pagina = 0;
    /** Letture dell'elenco: vale solo l'ultima partita; {@code inCorso} finché non arriva in fondo. */
    letture = new LetturaRecente();
    /**
     * Una rilettura arrivata durante un'altra lettura dell'elenco, da fare appena finisce; automatica solo se lo
     * erano tutte quelle rimandate. Null se non ce n'è.
     */
    rileggiDopo = null;
    aperto = false;
    nomiComuni = null;
    /** Filtro e notifica più recente dell'elenco mostrato; manca mentre si legge un altro elenco e dopo un errore. */
    vista = null;
    segnaTutteInCorso = false;

    /** Timer della prima scadenza tra le azioni in attesa mostrate. */
    timerScadenza = null;

    /** Notifiche in lettura o in attesa che la pagina di destinazione sostituisca questa. */
    inApertura = new Set();

    constructor(pannello, doc, leggi, finestra, segui, adesso) {
        this.adesso = adesso;
        this.pannello = pannello;
        this.doc = doc;
        this.leggi = leggi;
        this.finestra = finestra;
        this.segui = segui;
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
        this.aggiornaContatore = inSerie(async ({ automatica }) => {
            const { nonLette } = await leggi(API_NOTIFICHE + '/non-lette', { automatica });
            this.mostraContatore(nonLette);
        }, 'Contatore delle notifiche non disponibile');
        this.azioniRiga = {
            area: this.area,
            apri: (notifica, collegamento, evento) => this.apri(notifica, collegamento, evento),
            segna: (notifica, voce, collegamento, pulsante) => this.segnaDaPulsante(notifica, voce, collegamento, pulsante),
            decidi: (notifica, voce, passo, pulsante) => this.decidi(notifica, voce, passo, pulsante),
            adesso: () => this.adesso()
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
        // Un avviso letto fuori dalla campanella, per esempio aprendolo nella vista «Avvisi».
        this.doc.addEventListener('notifiche:lette', this.aggiornaContatore);
        // Una notifica nuova, letta altrove o tolta: contatore e, a pannello aperto, l'elenco mostrato (#441).
        // La prima lettura del contatore parte quando il server segue già la pagina: all'apertura si legge una volta.
        this.segui('notifiche', occasione => Promise.all([
            this.aggiornaContatore(occasione), this.rileggiAperto(occasione)
        ]), { primaLettura: occasione => this.aggiornaContatore(occasione) });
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
        if (precedente !== null && numero > precedente) {
            this.annuncia(testoNuove(numero - precedente));
            // Le app mostrano le notifiche nuove anche fuori dalla pagina (notifiche-sistema.js).
            this.doc.dispatchEvent(new CustomEvent('notifiche:nuove', { detail: { nuove: numero - precedente } }));
        }
    }

    /**
     * «Segna tutte come lette» compare solo se l'elenco mostrato può avere notifiche non lette: con una categoria, se
     * ne mostra almeno una o non è ancora caricato tutto. Mentre si legge un altro elenco, e dopo un errore, resta
     * fermo: segnerebbe un filtro che il pannello non mostra.
     */
    aggiornaSegnaTutte() {
        const { vista, parti } = this;
        const possibili = !vista?.categoria || this.mostrate.length < this.totale
            || this.mostrate.some(notifica => !notifica.lettaIl);
        parti.tutte.hidden = !this.nonLette || !this.mostrate.length || !possibili;
        if (vista && !this.segnaTutteInCorso) parti.tutte.removeAttribute('aria-disabled');
        else parti.tutte.setAttribute('aria-disabled', 'true');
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
        const lettura = this.letture.avvia();
        const filtro = this.filtro();
        this.mostraAttesa(numero);
        try {
            const risposta = await this.leggi(indirizzoPagina(filtro, numero), { ...LETTURA_ELENCO, signal: lettura.signal });
            const comuni = await this.leggiComuni(risposta.elementi);
            if (!lettura.attuale()) return;
            const righe = this.mostraPagina(risposta, comuni, { filtro, pagina: numero, aggiungi: numero > 0 });
            // Dopo «Mostra altre» il focus va alla prima notifica aggiunta, perché il pulsante può sparire.
            if (numero > 0) (righe[0] ?? this.parti.elenco.lastElementChild)?.querySelector('a')?.focus();
        } catch (causa) {
            if (lettura.attuale()) this.mostraErrore(causa, numero === 0);
        } finally {
            this.concludiLettura(lettura);
        }
    }

    concludiLettura(lettura) {
        if (!lettura.attuale()) return;
        this.letture.conclusa(lettura);
        if (!this.rileggiDopo) return;
        const occasione = this.rileggiDopo;
        this.rileggiDopo = null;
        void this.rileggiAperto(occasione).catch(causa =>
            registraErrore('Aggiornamento automatico delle notifiche non riuscito', causa));
    }

    /** Rimanda la rilettura a quando finisce la lettura in corso. */
    rimandaRilettura(automatica) {
        this.rileggiDopo = { automatica: (this.rileggiDopo?.automatica ?? true) && automatica };
    }

    /**
     * Rilettura automatica del pannello aperto: tornano le pagine già mostrate, senza indicatori di attesa e senza
     * spostare chi legge. Il focus su una notifica resta su quella notifica, o va al titolo del pannello se non c'è
     * più. Una lettura dell'elenco in corso ha la precedenza: la rilettura riparte quando finisce.
     *
     * @param {{automatica?: boolean}} [occasione] quella degli aggiornamenti automatici
     */
    async rileggiAperto({ automatica = false } = {}) {
        if (!this.aperto) return;
        if (this.letture.inCorso) {
            this.rimandaRilettura(automatica);
            return;
        }
        const lettura = this.letture.avvia();
        const { vista } = this;
        const filtro = vista ?? this.filtro();
        const ultima = vista ? this.pagina : 0;
        try {
            const pagine = await this.leggiPagine(filtro, ultima, { automatica, signal: lettura.signal });
            const comuni = await this.leggiComuni(pagine.elementi);
            if (!lettura.attuale()) {
                this.rimandaRilettura(automatica);
                return;
            }
            // Il focus si legge adesso, non all'inizio della lettura: nel frattempo chi legge può averlo spostato.
            const focus = this.focusNelPannello();
            const righe = this.mostraPagina(pagine, comuni, { filtro, pagina: ultima, aggiungi: false });
            this.ripristinaFocus(focus, righe);
        } catch (causa) {
            // Annullata da una lettura più recente: riparte quando quella finisce.
            if (lettura.attuale()) throw causa;
            this.rimandaRilettura(automatica);
        } finally {
            this.concludiLettura(lettura);
        }
    }

    /** {@return dove sta il focus nell'elenco: la notifica e se è sul suo pulsante; o «Riprova»; o nulla} */
    focusNelPannello() {
        const attivo = this.doc.activeElement;
        const { elenco, riprova } = this.parti;
        if (attivo === riprova && !riprova.hidden) return { riprova: true };
        const indice = elenco.contains(attivo) ? [...elenco.children].findIndex(riga => riga.contains(attivo)) : -1;
        const notifica = this.mostrate[indice];
        return notifica ? { id: notifica.id, pulsante: attivo.tagName === 'BUTTON' } : null;
    }

    ripristinaFocus(focus, righe) {
        if (!focus) return;
        if (focus.riprova) {
            if (this.parti.riprova.hidden) this.parti.titolo.focus();
            return;
        }
        const riga = righe[this.mostrate.findIndex(notifica => notifica.id === focus.id)];
        const destinazione = riga && (focus.pulsante ? riga.querySelector('button') : null) || riga?.querySelector('a');
        (destinazione ?? this.parti.titolo).focus();
    }

    /**
     * Rilegge l'elenco dopo una lettura singola. Con «Solo non lette» la notifica letta esce e le pagine del server
     * scorrono di una posizione, quindi si rileggono le pagine già mostrate. Una lettura dell'elenco partita prima
     * della lettura singola, ancora in corso o già mostrata, la farebbe tornare da leggere: si annulla e si rilegge la
     * vista attuale, o la prima pagina del filtro scelto se un altro elenco era in arrivo. Il focus va alla notifica
     * nella stessa posizione, o al titolo del pannello se l'elenco è vuoto.
     *
     * @param {number} posizione posizione nell'elenco della notifica letta
     */
    async ricaricaMostrate(posizione) {
        const lettura = this.letture.avvia();
        const { parti, vista } = this;
        const filtro = vista ?? this.filtro();
        parti.altre.setAttribute('aria-disabled', 'true');
        parti.elenco.setAttribute('aria-busy', 'true');
        try {
            const pagine = await this.leggiPagine(filtro, vista ? this.pagina : 0, { signal: lettura.signal });
            const comuni = await this.leggiComuni(pagine.elementi);
            if (!lettura.attuale()) return;
            const righe = this.mostraPagina(pagine, comuni, { filtro, pagina: pagine.pagina, aggiungi: false });
            const voce = righe[Math.min(posizione, righe.length - 1)];
            if (voce) this.annuncia('Notifica segnata come letta.');
            (voce?.querySelector('a') ?? parti.titolo).focus();
        } catch (causa) {
            if (lettura.attuale()) this.mostraErrore(causa, true);
        } finally {
            this.concludiLettura(lettura);
        }
    }

    /** {@return notifiche dalla prima pagina a quella indicata, in un solo elenco, con meno richieste possibile} */
    async leggiPagine(filtro, ultima, { automatica = false, signal } = {}) {
        const opzioni = { ...LETTURA_ELENCO, ...(automatica ? { automatica } : {}), ...(signal ? { signal } : {}) };
        const quante = (ultima + 1) * PER_PAGINA;
        const dimensione = Math.min(MASSIMO_PER_LETTURA, quante);
        const blocchi = await Promise.all(Array.from({ length: Math.ceil(quante / dimensione) },
            (_, blocco) => this.leggi(indirizzoPagina(filtro, blocco, dimensione), opzioni)));
        const elementi = blocchi.flatMap(blocco => blocco.elementi).slice(0, quante);
        return { elementi, totale: blocchi.at(-1).totale, pagina: ultima };
    }

    /** Mentre si legge, «Mostra altre» e «Segna tutte» restano fermi: varrebbero per l'elenco che sta per cambiare. */
    mostraAttesa(numero) {
        const { parti } = this;
        parti.altre.setAttribute('aria-disabled', 'true');
        if (numero > 0) return;
        this.vista = null;
        this.aggiornaSegnaTutte();
        parti.elenco.setAttribute('aria-busy', 'true');
        if (!this.mostrate.length) {
            parti.stato.classList.remove('picus-esito');
            attesaNelNodo(parti.stato, 'Caricamento delle notifiche');
        }
    }

    /**
     * Mostra le notifiche lette: la prima pagina, o le pagine rilette insieme, sostituisce l'elenco; una pagina in più
     * si aggiunge. Una notifica già mostrata non si ripete: le pagine scorrono quando ne arrivano di nuove.
     *
     * @returns {HTMLElement[]} righe mostrate ora
     */
    mostraPagina({ elementi, totale }, comuni, { filtro, pagina, aggiungi }) {
        const { parti } = this;
        const presenti = new Set(aggiungi ? this.mostrate.map(notifica => notifica.id) : []);
        const nuove = [];
        for (const notifica of elementi) {
            if (presenti.has(notifica.id)) continue;
            presenti.add(notifica.id);
            nuove.push(notifica);
        }
        this.pagina = pagina;
        this.totale = totale;
        this.mostrate = aggiungi ? this.mostrate.concat(nuove) : nuove;
        if (!aggiungi) this.vista = { ...filtro, fino: nuove[0]?.registrataIl };
        const righe = nuove.map(notifica => rigaNotifica(notifica, { ...this.azioniRiga, comuni }));
        if (aggiungi) parti.elenco.append(...righe);
        else parti.elenco.replaceChildren(...righe);
        parti.elenco.removeAttribute('aria-busy');
        parti.altre.removeAttribute('aria-disabled');
        parti.altre.hidden = (pagina + 1) * PER_PAGINA >= totale;
        parti.riprova.hidden = true;
        this.aggiornaSegnaTutte();
        parti.stato.classList.remove('picus-esito');
        mostraEsito(parti.stato, '');
        parti.stato.textContent = this.mostrate.length ? '' : testoVuoto(filtro);
        if (!this.mostrate.length) this.annuncia(parti.stato.textContent);
        this.programmaScadenza();
        return righe;
    }

    /**
     * Se la prima pagina non arriva, l'elenco di prima non resta al suo posto: potrebbe essere di un altro filtro. Il
     * focus rimasto su una riga tolta passa a «Riprova».
     */
    mostraErrore(causa, svuota) {
        const { parti } = this;
        registraErrore('Notifiche non disponibili', causa);
        const focusNellElenco = svuota && parti.elenco.contains(this.doc.activeElement);
        if (svuota) {
            this.mostrate = [];
            this.totale = 0;
            parti.elenco.replaceChildren();
            parti.altre.hidden = true;
        }
        parti.elenco.removeAttribute('aria-busy');
        parti.altre.removeAttribute('aria-disabled');
        this.aggiornaSegnaTutte();
        parti.stato.classList.add('picus-esito');
        mostraEsito(parti.stato, 'Notifiche non caricate. ' + motivoErrore(causa), { errore: true });
        parti.riprova.hidden = false;
        this.annuncia(parti.stato.textContent);
        if (focusNellElenco) parti.riprova.focus();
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

    /**
     * Prima si registra la lettura, poi si apre la pagina: la richiesta non si perde con la navigazione. Un altro tocco
     * sulla stessa notifica viene trattenuto anche durante il caricamento del dettaglio, quando la riga
     * può essere già stata ridisegnata come letta.
     */
    apri(notifica, collegamento, evento) {
        if (!clicSemplice(evento)) return;
        if (this.inApertura.has(notifica.id)) {
            evento.preventDefault();
            return;
        }
        if (notifica.lettaIl) return;
        evento.preventDefault();
        void this.apriDopoLettura(notifica, collegamento.href);
    }

    /**
     * Il pannello protegge la lista fino a pagehide. Se il browser annulla il passaggio, solo il link
     * interessato si sblocca. Un ritorno dalla cache non deve rilanciare una vecchia lettura.
     */
    async apriDopoLettura(notifica, indirizzo) {
        const { finestra, pannello } = this;
        const attesa = new AbortController();
        const { signal } = attesa;
        this.inApertura.add(notifica.id);
        const libera = () => {
            attesa.abort();
            this.inApertura.delete(notifica.id);
        };
        const esci = () => {
            libera();
            pannello.hidePopover?.();
        };
        finestra.addEventListener('pagehide', esci, { signal });
        finestra.addEventListener('pageshow', evento => { if (evento.persisted) esci(); }, { signal });
        try {
            await this.segnaLetta(notifica);
        } catch (causa) {
            registraErrore('Lettura della notifica non registrata', causa);
        }
        if (signal.aborted) return;

        // Anche la navigazione interna alla dashboard e la chiusura esplicita lasciano vivo il documento.
        finestra.addEventListener('hashchange', esci, { signal });
        pannello.addEventListener('beforetoggle', evento => {
            if (evento.newState === 'closed') libera();
        }, { signal });
        finestra.navigation?.addEventListener('navigate', evento => {
            evento.signal.addEventListener('abort', libera, { signal });
        }, { once: true, signal });
        finestra.navigation?.addEventListener('navigatesuccess', esci, { signal });
        try {
            finestra.location.assign(indirizzo);
        } catch (causa) {
            libera();
            registraErrore('Impossibile aprire la notifica', causa);
        }
    }

    /** aria-disabled e non disabled: un pulsante disabilitato perderebbe il focus durante la lettura. */
    async segnaDaPulsante(notifica, voce, collegamento, pulsante) {
        if (pulsante.getAttribute('aria-disabled') === 'true') return;
        pulsante.setAttribute('aria-disabled', 'true');
        try {
            await this.segnaLetta(notifica);
        } catch (causa) {
            pulsante.removeAttribute('aria-disabled');
            this.annuncia('Notifica non segnata come letta. ' + motivoErrore(causa));
            return;
        }
        const daRileggere = this.vista?.soloNonLette || this.letture.inCorso
            || !this.parti.elenco.contains(voce);
        if (daRileggere) {
            await this.ricaricaMostrate(Math.max(0, this.mostrate.findIndex(mostrata => mostrata.id === notifica.id)));
            return;
        }
        voce.dataset.letta = 'true';
        collegamento.querySelector('.sr-only')?.remove();
        pulsante.remove();
        collegamento.focus();
    }

    /**
     * Conferma o annulla l'azione di una notifica. La riga si ridisegna con l'esito e il contatore si rilegge, perché il
     * server segna la notifica come letta. Se l'azione non si può più scegliere (scaduta, già conclusa), si dice il
     * motivo e si rilegge l'elenco; un errore di rete lascia i pulsanti per riprovare.
     */
    async decidi(notifica, voce, passo, pulsante) {
        const comandi = [...voce.querySelectorAll('.notifica-comandi button')];
        if (pulsante.getAttribute('aria-disabled') === 'true') return;
        for (const comando of comandi) comando.setAttribute('aria-disabled', 'true');
        try {
            const risposta = await this.leggi(`/api/assistenti/azioni/${encodeURIComponent(notifica.azione.id)}/${passo}`,
                { method: 'POST' });
            notifica.azione.esito = risposta?.esito ?? (passo === 'conferma' ? 'ESEGUITA' : 'ANNULLATA');
            notifica.lettaIl ??= new Date(this.adesso()).toISOString();
            disegnaAzione(voce, notifica, { ...this.azioniRiga, comuni: new Map() });
            voce.querySelector('a')?.focus();
            this.annuncia(testoScelta(passo, risposta));
        } catch (causa) {
            if (!causa?.stato || [401, 403, 429].includes(causa.stato)) {
                for (const comando of comandi) comando.removeAttribute('aria-disabled');
                this.annuncia('Scelta non registrata. ' + motivoErrore(causa));
                return;
            }
            this.annuncia(causa.messaggioServer || motivoErrore(causa));
            await this.rileggiAperto().catch(errore => registraErrore('Notifiche non rilette', errore));
        }
        void this.aggiornaContatore();
        this.doc.dispatchEvent(new CustomEvent(EVENTO_AZIONI_ASSISTENTI));
    }

    /**
     * Alla prima scadenza tra le azioni in attesa mostrate, le loro righe diventano «Scaduta» e il contatore si
     * rilegge: le azioni scadute non contano tra le non lette.
     */
    programmaScadenza() {
        clearTimeout(this.timerScadenza);
        const adesso = this.adesso();
        const scadenze = this.mostrate.filter(notifica => notifica.azione && statoAzione(notifica.azione, adesso) === 'attesa')
            .map(notifica => Date.parse(notifica.azione.scadeIl));
        if (!scadenze.length) return;
        this.timerScadenza = setTimeout(() => this.segnaScadute(), Math.min(2 ** 31 - 1, Math.min(...scadenze) - adesso + 250));
        this.timerScadenza?.unref?.();
    }

    segnaScadute() {
        const adesso = this.adesso();
        const { elenco } = this.parti;
        let scadute = 0;
        this.mostrate.forEach((notifica, indice) => {
            const voce = elenco.children[indice];
            if (!notifica.azione || voce?.dataset.azione !== 'attesa' || statoAzione(notifica.azione, adesso) !== 'scaduta') return;
            disegnaAzione(voce, notifica, { ...this.azioniRiga, comuni: new Map() });
            scadute += 1;
        });
        if (scadute) void this.aggiornaContatore();
        this.programmaScadenza();
    }

    /**
     * Segna le notifiche dell'elenco mostrato, con la sua categoria, fino alla più recente: una arrivata dopo resta da
     * leggere.
     */
    async segnaTutte() {
        const { vista, parti } = this;
        if (!vista?.fino || this.segnaTutteInCorso) return;
        this.segnaTutteInCorso = true;
        this.aggiornaSegnaTutte();
        const parametri = new URLSearchParams({ fino: vista.fino });
        if (vista.categoria) parametri.set('categoria', vista.categoria);
        try {
            const { lette } = await this.leggi(`${API_NOTIFICHE}/lettura?${parametri}`, { method: 'POST' });
            this.annuncia(testoLette(lette));
            await Promise.all([this.aggiornaContatore(), this.carica(0)]);
            if (!this.pannello.contains(this.doc.activeElement)) parti.titolo.focus();
        } catch (causa) {
            this.annuncia('Notifiche non segnate come lette. ' + motivoErrore(causa));
        } finally {
            this.segnaTutteInCorso = false;
            this.aggiornaSegnaTutte();
        }
    }
}

/**
 * Collega la campanella della testata al suo pannello. Le pagine senza campanella, come quelle prima dell'accesso,
 * restano come sono.
 *
 * @param {Document} doc pagina con la campanella
 * @param {{leggi?: typeof api, finestra?: Window, segui?: typeof iscrivi, adesso?: () => number}} dipendenze chiamate
 *     al server, finestra, iscrizione ai segnali del server e istante attuale, sostituibili nei test
 * @returns {CentroNotifiche | null} centro collegato, con area e aggiornaContatore
 */
export function collegaCentroNotifiche(doc = document, {
    leggi = api, finestra = window, segui = iscrivi, adesso = () => Date.now()
} = {}) {
    const pannello = doc.getElementById('centro-notifiche');
    if (!pannello) return null;
    const centro = new CentroNotifiche(pannello, doc, leggi, finestra, segui, adesso);
    centro.collega();
    return centro;
}
