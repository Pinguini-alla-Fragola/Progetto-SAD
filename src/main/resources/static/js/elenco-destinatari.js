/**
 * Elenco dei destinatari di una comunicazione, uguale nel modulo di invio e nella pagina della comunicazione inviata:
 * ricerca per nome, filtro del comune (si scrive e si sceglie, tra i soli comuni dell'elenco, con quanti sono),
 * eventuale filtro del tipo e una fila di pillole con i conteggi; dieci righe per pagina. L'elenco arriva intero dal
 * server (al massimo qualche centinaio di account): ricerca, filtri, conteggi e pagine si fanno qui.
 */
import { collegaCampoComune } from './campo-comune.js';
import { el } from './dom.js';

export const DESTINATARI_PER_PAGINA = 10;

/** Nome del tipo di un destinatario, come lo mostrano righe e filtri. */
export const NOMI_TIPO = Object.freeze({ OPT: 'OPT', OPERATORE: 'Operatore' });

let progressivo = 0;

function normalizza(testo) {
    return String(testo ?? '').normalize('NFD').replace(/\p{Diacritic}/gu, '').toLocaleLowerCase('it').trim();
}

/** {@return «OPT · Caserta»: tipo e comune del destinatario, quelli che si conoscono} */
export function descriviDestinatario(voce) {
    return [NOMI_TIPO[voce.tipo], voce.comune].filter(Boolean).join(' · ');
}

function pulsante(testo, classe, azione) {
    const nodo = el('button', testo, classe);
    nodo.type = 'button';
    nodo.addEventListener('click', azione);
    return nodo;
}

/**
 * Elenco con filtri e pagine. Le righe le disegna chi lo usa, con {@code riga}; {@code barra}, se c'è, sta tra i
 * filtri e le righe (la selezione nel modulo di invio, il promemoria nella pagina inviata) e {@code alDisegno} la
 * aggiorna dopo ogni cambio.
 *
 * Le pillole sono un filtro come gli altri: {@code [valore, testo, tiene]}, con «Tutti» aggiunta per prima. Ogni
 * pillola mostra quanti tiene insieme agli altri filtri, così i numeri rispondono a «e tra questi?».
 */
export class ElencoDestinatari {

    constructor(contenitore, {
        pillole, etichettaPillole, riga, barra = null, alDisegno = () => {}, filtroTipo = false,
        vuoto = 'Non ci sono destinatari.', classeRighe = ''
    }) {
        this.contenitore = contenitore;
        this.riga = riga;
        this.alDisegno = alDisegno;
        this.testoVuoto = vuoto;
        this.voci = [];
        this.stato = { testo: '', comune: '', tipo: '', pillola: '', pagina: 0 };
        this.id = 'destinatari-' + ++progressivo;
        this.costruisci({ etichettaPillole, barra, filtroTipo, classeRighe });
        this.vociPillole(pillole);
    }

    costruisci({ etichettaPillole, barra, filtroTipo, classeRighe }) {
        this.strumenti = el('div', null, 'list-tools');
        const ricerca = el('label', null, 'list-search campo');
        this.ricerca = el('input', null, 'form-control');
        this.ricerca.type = 'search';
        this.ricerca.autocomplete = 'off';
        this.ricerca.maxLength = 100;
        this.ricerca.placeholder = 'Cerca per nome';
        // Ricerca e filtri non sono campi del modulo che li contiene: non si inviano e il reset non li tocca.
        this.ricerca.setAttribute('form', '');
        ricerca.append(el('span', 'Cerca per nome', 'sr-only'), this.ricerca);
        this.ricerca.addEventListener('input', () => this.filtra({ testo: this.ricerca.value }));
        this.ricerca.addEventListener('keydown', evento => {
            if (evento.key === 'Enter') evento.preventDefault();
        });

        const filtri = el('div', null, 'list-filters');
        const comune = el('label', null, 'campo filtro-comune');
        this.comune = el('select', null, 'form-control');
        this.comune.id = this.id + '-comune';
        this.comune.dataset.filter = 'comune';
        this.comune.setAttribute('form', '');
        this.comune.append(new Option('Tutti', ''));
        comune.append(el('span', 'Comune'), this.comune);
        filtri.append(comune);
        // Il campo si scrive: scegliere un comune e cancellarne il nome cambiano entrambi il filtro.
        for (const evento of ['change', 'input']) {
            this.comune.addEventListener(evento, () => this.filtra({ comune: this.comune.value }));
        }
        this.tipo = null;
        if (filtroTipo) {
            const tipo = el('label', null, 'campo');
            this.tipo = el('select', null, 'form-control');
            this.tipo.dataset.filter = 'tipo';
            this.tipo.setAttribute('form', '');
            this.tipo.append(new Option('Tutti', ''), new Option('OPT', 'OPT'), new Option('Operatori', 'OPERATORE'));
            tipo.append(el('span', 'Tipo'), this.tipo);
            tipo.hidden = true;
            filtri.append(tipo);
            this.tipo.addEventListener('change', () => this.filtra({ tipo: this.tipo.value }));
        }
        this.azzera = pulsante('Cancella filtri', 'btn btn-secondary btn-sm btn-quiet', () => this.cancellaFiltri());
        this.pillole = el('div', null, 'list-pills');
        this.pillole.setAttribute('role', 'group');
        this.pillole.setAttribute('aria-label', etichettaPillole);
        this.strumenti.append(ricerca, filtri, this.azzera, this.pillole);

        this.righe = el('ul', null, ['destinatari-righe', classeRighe].filter(Boolean).join(' '));
        this.esito = el('p', null, 'picus-esito');
        this.esito.setAttribute('role', 'status');
        this.pagine = el('div', null, 'list-pagination');
        this.testoPagine = el('span');
        this.testoPagine.tabIndex = -1;
        this.precedenti = pulsante('Precedenti', 'btn btn-secondary btn-sm', () => this.vaiA(this.stato.pagina - 1));
        this.successivi = pulsante('Successivi', 'btn btn-secondary btn-sm', () => this.vaiA(this.stato.pagina + 1));
        const comandi = el('span', null, 'pagine');
        comandi.append(this.precedenti, this.successivi);
        this.pagine.append(this.testoPagine, comandi);
        this.contenitore.append(this.strumenti, ...(barra ? [barra] : []), this.righe, this.esito, this.pagine);
        collegaCampoComune(this.comune, { segnaposto: 'Tutti', segnapostoRicerca: 'Digita il comune' });
        this.mostraVuoto();
        this.esito.textContent = 'Caricamento dei destinatari…';
    }

    /** Sostituisce le pillole, con «Tutti» per prima; quella premuta resta se c'è ancora. */
    vociPillole(voci) {
        this.filtriPillole = new Map([['', () => true], ...voci.map(([valore, , tiene]) => [valore, tiene])]);
        this.pulsantiPillole = new Map();
        this.pillole.replaceChildren(...[['', 'Tutti'], ...voci].map(([valore, testo]) => {
            const voce = pulsante(null, 'list-pill', () => {
                if (this.stato.pillola !== valore) this.filtra({ pillola: valore });
            });
            voce.append(el('span', testo), el('b'));
            this.pulsantiPillole.set(valore, voce);
            return voce;
        }));
        if (!this.filtriPillole.has(this.stato.pillola)) this.stato.pillola = '';
    }

    /**
     * Sostituisce l'elenco: i comuni proposti sono quelli dei destinatari, con quanti sono. Le opzioni del comune si
     * ricreano solo se comuni o numeri cambiano, così una rilettura non tocca il campo mentre lo si usa.
     */
    imposta(voci) {
        this.voci = voci;
        const comuni = new Map();
        for (const { comune } of voci) {
            if (comune) comuni.set(comune, (comuni.get(comune) ?? 0) + 1);
        }
        const ordinati = [...comuni].sort(([a], [b]) => a.localeCompare(b, 'it'));
        const firma = JSON.stringify(ordinati);
        if (firma !== this.firmaComuni) {
            this.firmaComuni = firma;
            this.comune.replaceChildren(new Option('Tutti', ''), ...ordinati.map(([nome, quanti]) => {
                const opzione = new Option(nome, nome);
                opzione.dataset.nome = nome;
                opzione.dataset.territorio = String(quanti);
                return opzione;
            }));
        }
        if (!comuni.has(this.stato.comune)) this.stato.comune = '';
        this.comune.value = this.stato.comune;
        // Il tipo serve solo se nell'elenco ci sono OPT e operatori insieme.
        if (this.tipo) {
            const misto = new Set(voci.map(voce => voce.tipo)).size > 1;
            this.tipo.parentElement.hidden = !misto;
            if (!misto) this.stato.tipo = '';
            this.tipo.value = this.stato.tipo;
        }
        this.disegna();
    }

    /** Premi una pillola senza passare dal clic, per esempio «Non hanno inviato» all'apertura del promemoria. */
    premi(valore) {
        this.filtra({ pillola: this.filtriPillole.has(valore) ? valore : '' });
    }

    filtra(cambi) {
        Object.assign(this.stato, cambi, { pagina: 0 });
        this.disegna();
    }

    get filtrato() {
        return Boolean(this.stato.testo.trim() || this.stato.comune || this.stato.tipo || this.stato.pillola);
    }

    /** Ricerca, comune e tipo: i filtri che valgono anche per i conteggi delle pillole. */
    tieneSenzaPillola(voce) {
        const parole = normalizza(this.stato.testo).split(/\s+/).filter(Boolean);
        const nome = normalizza(voce.nome);
        return parole.every(parola => nome.includes(parola))
            && (!this.stato.comune || voce.comune === this.stato.comune)
            && (!this.stato.tipo || voce.tipo === this.stato.tipo);
    }

    /** {@return i destinatari di tutti i filtri, in tutte le pagine} */
    get filtrate() {
        const tiene = this.filtriPillole.get(this.stato.pillola);
        return this.voci.filter(voce => this.tieneSenzaPillola(voce) && tiene(voce));
    }

    /** Toglie ricerca e filtri; con il pulsante «Cancella filtri» il fuoco torna alla ricerca. */
    cancellaFiltri({ fuoco = true } = {}) {
        Object.assign(this.stato, { testo: '', comune: '', tipo: '', pillola: '', pagina: 0 });
        this.ricerca.value = '';
        this.comune.value = '';
        // Il campo del comune si allinea al <select> sull'evento change.
        this.comune.dispatchEvent(new Event('change'));
        if (this.tipo) this.tipo.value = '';
        this.disegna();
        if (fuoco) this.ricerca.focus();
    }

    vaiA(pagina) {
        this.stato.pagina = pagina;
        this.disegna(true);
    }

    mostraVuoto() {
        this.strumenti.hidden = true;
        this.righe.replaceChildren();
        this.righe.hidden = true;
        this.pagine.hidden = true;
    }

    /** Toglie l'elenco mentre se ne legge uno nuovo: finché non arriva non c'è nulla da scegliere. */
    mostraCaricamento() {
        this.voci = [];
        this.mostraVuoto();
        this.esito.classList.remove('picus-errore');
        this.esito.textContent = 'Caricamento dei destinatari…';
        this.alDisegno();
    }

    /** Mostra un problema al posto dell'elenco, per esempio una lettura non riuscita. */
    mostraProblema(testo) {
        this.voci = [];
        this.mostraVuoto();
        this.esito.textContent = testo;
        this.esito.classList.add('picus-errore');
        this.alDisegno();
    }

    /** Ridisegna righe, conteggi e pagine; con {@code fuocoPagine} il fuoco va al conteggio delle pagine. */
    disegna(fuocoPagine = false) {
        const base = this.voci.filter(voce => this.tieneSenzaPillola(voce));
        for (const [valore, voce] of this.pulsantiPillole) {
            voce.setAttribute('aria-pressed', String(valore === this.stato.pillola));
            const tiene = this.filtriPillole.get(valore);
            voce.lastElementChild.textContent = String(base.filter(destinatario => tiene(destinatario)).length);
        }
        const filtrate = this.filtrate;
        const pagineTotali = Math.max(1, Math.ceil(filtrate.length / DESTINATARI_PER_PAGINA));
        this.stato.pagina = Math.max(0, Math.min(this.stato.pagina, pagineTotali - 1));
        const primo = this.stato.pagina * DESTINATARI_PER_PAGINA;
        const visibili = filtrate.slice(primo, primo + DESTINATARI_PER_PAGINA);
        this.righe.replaceChildren(...visibili.map(voce => this.riga(voce)));
        this.strumenti.hidden = !this.voci.length;
        this.azzera.hidden = !this.filtrato;
        this.righe.hidden = !visibili.length;
        this.esito.classList.remove('picus-errore');
        this.esito.textContent = !this.voci.length ? this.testoVuoto
            : filtrate.length ? '' : 'Nessun destinatario con questi filtri.';
        this.testoPagine.textContent = filtrate.length ? `${primo + 1}–${primo + visibili.length} di ${filtrate.length}` : '';
        this.precedenti.disabled = this.stato.pagina === 0;
        this.successivi.disabled = this.stato.pagina + 1 >= pagineTotali;
        this.pagine.hidden = pagineTotali === 1;
        this.alDisegno();
        // Il pulsante premuto può diventare inattivo: il fuoco passa al conteggio, che dice dove si è arrivati.
        if (fuocoPagine) this.testoPagine.focus({ preventScroll: true });
    }
}
