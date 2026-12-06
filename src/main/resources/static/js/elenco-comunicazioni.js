import { formattaDataOra } from './formato-data.js';
import { api } from './area-client.js';
import { messaggioErrore } from './esiti-form.js';
import { communicationCards } from './communication-view.js';
import { el } from './dom.js';

const ATTESA_RICERCA_MS = 300;
const DESTINATARI = [['TUTTI', 'Tutti'], ['TUTTE_LE_OPT', 'Tutte le OPT'], ['GRUPPO_OPT', 'Gruppo di OPT'],
    ['TUTTI_GLI_OPERATORI', 'Tutti gli operatori'], ['GRUPPO_OPERATORI', 'Gruppo di operatori']];
const ALLEGATI = [['con', 'Con allegati'], ['senza', 'Senza allegati']];
const RICEZIONE = [['da-confermare', 'Da confermare'], ['confermata', 'Confermata']];

const formatoData = formattaDataOra;

/** Usi della pagina che spostano focus o scorrimento: dopo uno di questi, la pagina non li sposta più da sola. */
const INTERAZIONI = ['pointerdown', 'keydown', 'wheel', 'touchstart'];

/** {@return funzione che smette di ascoltare e dice se da adesso chi legge ha usato la pagina} */
function osservaInterazioni(doc = globalThis.document) {
    let usata = false;
    const segna = () => { usata = true; };
    for (const tipo of INTERAZIONI) doc?.addEventListener?.(tipo, segna, { capture: true, passive: true });
    return () => {
        for (const tipo of INTERAZIONI) doc?.removeEventListener?.(tipo, segna, { capture: true });
        return usata;
    };
}

/**
 * Al caricamento il browser porta il focus sull'àncora dell'indirizzo, la sezione #comunicazioni, nel primo
 * aggiornamento dello schermo dopo l'evento load: chi vuole il focus dentro la sezione aspetta quel momento.
 */
function dopoIlCaricamento(doc = globalThis.document) {
    const finestra = doc?.defaultView;
    if (!finestra) return Promise.resolve();
    return new Promise(fine => {
        const dopoLoSchermo = () => finestra.requestAnimationFrame(() => finestra.setTimeout(fine));
        if (doc.readyState === 'complete') dopoLoSchermo();
        else finestra.addEventListener('load', dopoLoSchermo, { once: true });
    });
}

function pulsante(testo, azione) {
    const nodo = el('button', testo, 'btn btn-secondary btn-sm');
    nodo.type = 'button';
    nodo.addEventListener('click', azione);
    return nodo;
}

function sceltaFiltro(etichetta, chiave, voci) {
    const contenitore = el('label', null, 'campo');
    const scelta = el('select', null, 'form-control');
    scelta.dataset.filtro = chiave;
    scelta.add(new Option('Tutti', ''));
    for (const [valore, testo] of voci) scelta.add(new Option(testo, valore));
    contenitore.append(el('span', etichetta), scelta);
    return { contenitore, scelta };
}

/**
 * Tiene conto di quale richiesta è l'ultima partita: una risposta arrivata in ritardo, di successo o di errore,
 * non deve sostituire quella di una richiesta più recente.
 */
export function ultimaRichiesta() {
    let ultima = 0;
    return () => {
        const questa = ++ultima;
        return () => questa === ultima;
    };
}

/**
 * Elenco delle comunicazioni chiesto al server una pagina alla volta: ricerca, filtri e numero della pagina
 * diventano parametri della richiesta, così valgono su tutto lo storico e il browser riceve solo la pagina
 * mostrata. Usa le stesse classi grafiche delle altre liste dell'area.
 */
export class ElencoComunicazioni {

    /**
     * Con «genere» l’elenco delle inviate contiene solo le comunicazioni o solo i promemoria; con «avvisiEmail» il
     * Banco vede anche gli avvisi email di ogni destinatario.
     */
    constructor(contenitore, { banco, genere = '', avvisiEmail = false }) {
        this.genere = genere;
        this.avvisiEmail = avvisiEmail;
        this.contenitore = contenitore;
        this.banco = banco;
        this.pagina = 0;
        this.daAprire = null;
        this.interazioni = null;
        this.nuovaRichiesta = ultimaRichiesta();
        this.costruisci();
    }

    costruisci() {
        const strumenti = el('div', null, 'list-tools');
        const ricerca = el('label', null, 'list-search campo');
        this.ricerca = el('input', null, 'form-control');
        this.ricerca.type = 'search';
        this.ricerca.autocomplete = 'off';
        this.ricerca.maxLength = 100;
        this.ricerca.placeholder = 'Oggetto, testo o nome allegato';
        ricerca.append(el('span', 'Cerca comunicazioni', 'sr-only'), this.ricerca);
        const filtri = el('div', null, 'list-filters');
        this.filtri = [...(this.banco ? [sceltaFiltro('Destinatari', 'destinatari', DESTINATARI)] : []),
            sceltaFiltro('Allegati', 'allegati', ALLEGATI)];
        if (!this.banco) this.filtri.push(sceltaFiltro('Ricezione', 'ricezione', RICEZIONE));
        filtri.append(...this.filtri.map(filtro => filtro.contenitore));
        strumenti.append(ricerca, filtri);

        this.riepilogo = el('p', null, 'list-summary sr-only');
        this.riepilogo.setAttribute('role', 'status');
        this.azzera = pulsante('Cancella filtri', () => this.cancellaFiltri());
        this.azzera.classList.add('btn-quiet');
        const stato = el('div', null, 'list-state');
        stato.append(this.riepilogo);
        strumenti.append(this.azzera);
        this.conteggio = document.querySelector?.('[data-conteggio="' + this.contenitore.id + '"]');

        this.voci = el('div', null, 'list-items');
        this.voci.setAttribute('role', 'list');
        this.vuoto = el('p', null, 'picus-empty');
        this.pagine = el('div', null, 'list-pagination');
        this.precedente = pulsante('Precedente', () => this.vaiA(this.pagina - 1));
        this.successiva = pulsante('Successiva', () => this.vaiA(this.pagina + 1));
        this.etichettaPagina = el('span', null, 'picus-meta');
        const bottoni = el('div', null, 'page-buttons');
        bottoni.append(this.precedente, this.etichettaPagina, this.successiva);
        this.pagine.append(bottoni);

        let attesa;
        this.ricerca.addEventListener('input', () => {
            clearTimeout(attesa);
            attesa = setTimeout(() => this.vaiA(0), ATTESA_RICERCA_MS);
        });
        this.ricerca.addEventListener('keydown', evento => {
            if (evento.key === 'Enter') evento.preventDefault();
        });
        for (const { scelta } of this.filtri) scelta.addEventListener('change', () => this.vaiA(0));

        this.contenitore.removeAttribute('aria-live');
        this.contenitore.classList.add('list-view');
        this.contenitore.replaceChildren(strumenti, stato, this.voci, this.vuoto, this.pagine);
    }

    parametri() {
        const parametri = new URLSearchParams({ pagina: String(this.pagina) });
        if (this.genere) parametri.set('genere', this.genere);
        const testo = this.ricerca.value.trim();
        if (testo) parametri.set('testo', testo);
        for (const { scelta } of this.filtri) {
            if (scelta.value) parametri.set(scelta.dataset.filtro, scelta.value);
        }
        return parametri;
    }

    vaiA(pagina) {
        this.pagina = Math.max(0, pagina);
        return this.carica();
    }

    cancellaFiltri() {
        this.ricerca.value = '';
        for (const { scelta } of this.filtri) scelta.value = '';
        this.ricerca.focus();
        return this.vaiA(0);
    }

    /** Chiede la pagina corrente; se nel frattempo è partita un'altra richiesta, questa risposta si scarta. */
    async carica() {
        const attuale = this.nuovaRichiesta();
        const indirizzo = (this.banco ? '/api/comunicazioni/inviate?' : '/api/comunicazioni/ricevute?')
            + this.parametri();
        this.contenitore.setAttribute('aria-busy', 'true');
        let mostrata = false;
        try {
            const risposta = await api(indirizzo);
            if (attuale()) mostrata = this.mostra(risposta);
        } catch (causa) {
            if (attuale()) this.mostraProblema(messaggioErrore(causa));
        } finally {
            if (attuale()) this.contenitore.removeAttribute('aria-busy');
        }
        if (mostrata && this.daAprire) await this.apriComunicazioneChiesta();
    }

    /**
     * Al prossimo elenco mostrato apre la comunicazione o il promemoria indicato, per esempio da una notifica, e gli
     * dà il focus. Aprirla non ne conferma la ricezione: il pulsante per confermarla resta nella scheda. Se intanto
     * chi legge usa la pagina, per esempio scrivendo nella ricerca, la scheda si apre lo stesso ma focus e
     * scorrimento restano dove li ha portati.
     */
    apriAlCaricamento(id) {
        this.interazioni?.();
        this.daAprire = id;
        this.interazioni = osservaInterazioni();
    }

    /** {@return se il focus è su un controllo: quello sulla sezione che contiene l'elenco viene dall'àncora} */
    focusSuUnControllo() {
        const attivo = globalThis.document?.activeElement;
        return Boolean(attivo) && attivo !== globalThis.document.body && !attivo.contains(this.contenitore);
    }

    /** Apre la scheda chiesta e, se chi legge non ha usato la pagina nel frattempo, la porta in vista con il focus. */
    async apriComunicazioneChiesta() {
        const id = this.daAprire;
        const paginaUsata = this.interazioni ?? (() => false);
        this.daAprire = null;
        this.interazioni = null;
        try {
            const attuale = this.nuovaRichiesta();
            const scheda = await this.schedaDaAprire(id, attuale);
            if (!scheda) return;
            const interruttore = scheda.querySelector('.riga-toggle');
            if (interruttore.getAttribute('aria-expanded') !== 'true') interruttore.click();
            await dopoIlCaricamento();
            if (paginaUsata() || this.focusSuUnControllo() || !attuale()) return;
            scheda.scrollIntoView({ block: 'start' });
            interruttore.focus({ preventScroll: true });
        } finally {
            paginaUsata();
        }
    }

    /** {@return scheda della comunicazione: quella mostrata, o letta da sola e messa in cima; null se non c'è} */
    async schedaDaAprire(id, attuale) {
        const mostrata = [...this.voci.children].find(voce => voce.getAttribute('data-comunicazione') === id);
        if (mostrata) return mostrata;
        try {
            const comunicazione = await api('/api/comunicazioni/' + encodeURIComponent(id));
            if (!attuale()) return null;
            const [scheda] = communicationCards([comunicazione], this.opzioniSchede());
            this.voci.prepend(scheda);
            return scheda;
        } catch (causa) {
            if (attuale()) {
                this.voci.prepend(el('p', 'Non è stato possibile aprire la comunicazione della notifica. '
                    + messaggioErrore(causa), 'picus-esito picus-errore'));
            }
            return null;
        }
    }

    opzioniSchede() {
        return {
            banco: this.banco, formatDate: formatoData, onConfirm: () => this.carica(),
            conRiscontri: this.banco, conConferma: !this.banco, conAvvisiEmail: this.banco && this.avvisiEmail
        };
    }

    /** {@return se la pagina è mostrata; false se ne è stata chiesta un'altra al suo posto} */
    mostra({ elementi, pagina, dimensione, totale }) {
        const pagineTotali = Math.max(1, Math.ceil(totale / dimensione));
        // Se la pagina chiesta non esiste più (per esempio dopo un filtro), si torna all'ultima disponibile.
        if (!elementi.length && totale > 0 && pagina >= pagineTotali) {
            void this.vaiA(pagineTotali - 1);
            return false;
        }
        this.pagina = pagina;
        this.voci.replaceChildren(...communicationCards(elementi, this.opzioniSchede()));
        const filtrato = Boolean(this.ricerca.value.trim()) || this.filtri.some(({ scelta }) => scelta.value);
        const primo = pagina * dimensione + 1;
        const nome = this.genere === 'promemoria' ? 'promemoria' : totale === 1 ? 'comunicazione' : 'comunicazioni';
        const conteggio = `${totale} ${nome}`;
        this.riepilogo.textContent = totale
            ? (pagineTotali > 1 ? `${primo}–${primo + elementi.length - 1} di ${conteggio}` : conteggio)
            : '';
        if (this.conteggio) this.conteggio.textContent = String(totale);
        this.vuoto.textContent = filtrato ? 'Nessun risultato con questi filtri.' : this.genere === 'promemoria' ? 'Nessun promemoria inviato.' : 'Nessuna comunicazione.';
        this.vuoto.hidden = totale > 0;
        this.azzera.hidden = !filtrato;
        this.precedente.disabled = pagina === 0;
        this.successiva.disabled = pagina + 1 >= pagineTotali;
        this.etichettaPagina.textContent = `Pagina ${pagina + 1} di ${pagineTotali}`;
        this.pagine.hidden = pagineTotali === 1;
        return true;
    }

    mostraProblema(testo) {
        const paragrafo = el('p', testo, 'picus-esito picus-errore');
        this.voci.replaceChildren(paragrafo);
        this.riepilogo.textContent = '';
        this.vuoto.hidden = true;
        this.pagine.hidden = true;
    }
}
