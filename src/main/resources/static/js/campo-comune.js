/**
 * Un solo campo per il comune: si scrive e si sceglie nello stesso riquadro. Parte da <select data-campo-comune>, che
 * resta nel modulo per nome, valore e validazione. Senza JavaScript si usa il <select>.
 */
let progressivo = 0;

function normalizza(testo) {
    return String(testo || '').normalize('NFD').replace(/\p{Diacritic}/gu, '').toLocaleLowerCase('it').trim();
}

/** "Napoli — Provincia di Napoli (NA)" diventa nome e territorio, senza espressioni regolari costose. */
function separaTerritorio(testo) {
    const trattino = testo.search(/[—–]/);
    if (trattino < 0) return [testo, ''];
    return [testo.slice(0, trattino).trim(), testo.slice(trattino + 1).trim()];
}

function leggiOpzioni(select) {
    return Array.from(select.options).filter(opzione => opzione.value).map(opzione => {
        const [nome, territorio] = separaTerritorio(opzione.textContent.trim());
        const voce = { codice: opzione.value, nome: opzione.dataset.nome || nome, territorio: opzione.dataset.territorio || territorio };
        return { ...voce, testo: normalizza(voce.nome) };
    });
}

/** Il campo di testo che prende il posto del <select> per scrivere e scegliere. */
function creaCampo(select, id, segnaposto) {
    const input = document.createElement('input');
    input.type = 'text';
    input.id = id + '-testo';
    input.className = 'form-control';
    input.placeholder = segnaposto;
    input.autocomplete = 'off';
    input.setAttribute('role', 'combobox');
    input.setAttribute('aria-autocomplete', 'list');
    input.setAttribute('aria-expanded', 'false');
    input.setAttribute('aria-controls', id + '-elenco');
    if (select.required) input.setAttribute('aria-required', 'true');
    if (select.hasAttribute('aria-describedby')) input.setAttribute('aria-describedby', select.getAttribute('aria-describedby'));
    // Il testo digitato serve solo a cercare: nel modulo viaggia il codice scelto nel <select>.
    input.setAttribute('form', '');
    return input;
}

function creaElenco(id) {
    const elenco = document.createElement('ul');
    elenco.id = id + '-elenco';
    elenco.className = 'comune-elenco';
    elenco.setAttribute('role', 'listbox');
    elenco.setAttribute('aria-label', 'Comuni');
    elenco.hidden = true;
    return elenco;
}

function creaStato() {
    const stato = document.createElement('span');
    stato.className = 'sr-only';
    stato.setAttribute('role', 'status');
    return stato;
}

/** Una voce dell'elenco: nome in evidenza e territorio accanto. */
function rigaComune(voce, id, scegli, premi) {
    const nodo = document.createElement('li');
    nodo.id = id;
    nodo.setAttribute('role', 'option');
    nodo.setAttribute('aria-selected', 'false');
    const nome = document.createElement('strong');
    nome.textContent = voce.nome;
    const territorio = document.createElement('span');
    territorio.textContent = voce.territorio;
    nodo.append(nome, territorio);
    // Sul computer annullare pointerdown tiene il focus nel campo; su iPhone il campo lo perde comunque.
    nodo.addEventListener('pointerdown', evento => {
        premi();
        evento.preventDefault();
    });
    nodo.addEventListener('click', () => scegli(voce));
    return nodo;
}

/** Il campo con ricerca di un <select> di comuni. */
class CampoComune {
    opzioni = [];
    visibili = [];
    attivo = -1;
    /** Testo scritto per cercare e non ancora diventato una scelta: nuove opzioni non lo cancellano. */
    bozza = false;
    /**
     * Pressione iniziata su un comune e non ancora diventata un click. Su iPhone il tocco toglie il focus al campo prima
     * del click: finché vale, l'uscita dal campo non chiude l'elenco, altrimenti il click cadrebbe sotto l'elenco.
     */
    sceltaInCorso = false;
    /** Il campo ha perso il focus durante la pressione: se il click non arriva, l'uscita si completa poi. */
    uscitaRimandata = false;

    constructor(select, { segnaposto, segnapostoRicerca }) {
        this.select = select;
        this.segnaposto = segnaposto;
        this.segnapostoRicerca = segnapostoRicerca;
        const id = select.id || 'comune-' + ++progressivo;
        this.input = creaCampo(select, id, segnaposto);
        this.elenco = creaElenco(id);
        this.stato = creaStato();
        const box = document.createElement('div');
        box.className = 'comune-box';
        box.append(this.input, this.elenco, this.stato);
        const etichetta = document.querySelector(`label[for="${id}"]`) ?? select.closest('label');
        select.before(box);
        if (etichetta) etichetta.htmlFor = this.input.id;
        select.classList.add('comune-origine');
        select.tabIndex = -1;
        select.setAttribute('aria-hidden', 'true');
    }

    chiudi() {
        this.sceltaInCorso = false;
        this.uscitaRimandata = false;
        this.elenco.hidden = true;
        this.attivo = -1;
        this.input.placeholder = this.segnaposto;
        this.input.setAttribute('aria-expanded', 'false');
        this.input.removeAttribute('aria-activedescendant');
    }

    evidenzia(indice) {
        const visibili = this.visibili;
        if (!visibili.length) return;
        this.attivo = (indice + visibili.length) % visibili.length;
        for (const [i, nodo] of [...this.elenco.children].entries()) nodo.setAttribute('aria-selected', String(i === this.attivo));
        const nodo = this.elenco.children[this.attivo];
        this.input.setAttribute('aria-activedescendant', nodo.id);
        nodo.scrollIntoView({ block: 'nearest' });
    }

    scegli(voce, avvisa = true) {
        this.bozza = false;
        this.select.value = voce?.codice ?? '';
        this.input.value = voce?.nome ?? '';
        this.input.title = voce ? [voce.nome, voce.territorio].filter(Boolean).join(' · ') : '';
        this.chiudi();
        if (avvisa) {
            this.input.removeAttribute('aria-invalid');
            this.select.dispatchEvent(new Event('change', { bubbles: true }));
        }
    }

    apri(tutti = false) {
        const ricerca = tutti ? '' : normalizza(this.input.value);
        this.visibili = this.opzioni.filter(voce => voce.testo.includes(ricerca))
            .sort((a, b) => Number(b.testo.startsWith(ricerca)) - Number(a.testo.startsWith(ricerca)));
        const elenco = this.elenco;
        elenco.replaceChildren(...this.visibili.map((voce, i) => rigaComune(voce, `${elenco.id}-${i}`, scelta => this.scegli(scelta),
            () => { this.sceltaInCorso = true; })));
        if (!this.visibili.length) {
            const vuoto = document.createElement('li');
            vuoto.className = 'comune-vuoto';
            vuoto.textContent = 'Nessun comune trovato';
            elenco.append(vuoto);
        }
        this.stato.textContent = this.visibili.length === 1 ? '1 comune' : this.visibili.length + ' comuni';
        const appenaAperto = elenco.hidden;
        elenco.hidden = false;
        // Sul telefono il campo sta spesso in fondo allo schermo: appena aperto, l'elenco ci entra per intero.
        if (appenaAperto) elenco.scrollIntoView({ block: 'nearest' });
        this.input.placeholder = this.segnapostoRicerca;
        this.input.setAttribute('aria-expanded', 'true');
        this.attivo = -1;
        this.input.removeAttribute('aria-activedescendant');
    }

    sincronizza() {
        const voce = this.opzioni.find(opzione => opzione.codice === this.select.value);
        if (voce || !this.select.value) this.scegli(voce, false);
    }

    /** Con nuove opzioni chi sta scrivendo tiene il suo testo e i suggerimenti aperti seguono le opzioni nuove. */
    rileggi() {
        this.opzioni = leggiOpzioni(this.select);
        if (!this.bozza || this.select.value) {
            this.sincronizza();
        } else if (!this.elenco.hidden) {
            // La voce evidenziata con la tastiera resta quella, se c'è ancora: Invio sceglie ciò che si vede.
            const evidenziata = this.visibili[this.attivo]?.codice;
            this.apri();
            const ritrovata = this.visibili.findIndex(voce => voce.codice === evidenziata);
            if (ritrovata >= 0) this.evidenzia(ritrovata);
            else if (this.input.value.trim()) this.evidenzia(0);
        }
    }

    #scrivi(evento) {
        evento.stopPropagation();
        this.bozza = true;
        if (this.select.value) {
            this.select.value = '';
            this.select.dispatchEvent(new Event('input', { bubbles: true }));
        }
        this.apri();
        if (this.input.value.trim()) this.evidenzia(0);
    }

    #tasto(evento) {
        this.sceltaInCorso = false;
        const aperto = !this.elenco.hidden;
        if (evento.key === 'ArrowDown' || evento.key === 'ArrowUp') {
            evento.preventDefault();
            this.#scorri(evento.key === 'ArrowDown' ? 1 : -1, aperto);
        } else if (evento.key === 'Enter' && aperto) {
            evento.preventDefault();
            if (this.visibili[this.attivo]) this.scegli(this.visibili[this.attivo]);
        } else if (evento.key === 'Escape' && aperto) {
            evento.preventDefault();
            evento.stopPropagation();
            this.sincronizza();
            this.chiudi();
        }
    }

    // Senza una voce evidenziata, Freccia giù parte dalla prima e Freccia su dall'ultima.
    #scorri(passo, aperto) {
        if (!aperto) this.apri(Boolean(this.select.value));
        this.evidenzia(this.attivo < 0 ? Math.min(passo, 0) : this.attivo + passo);
    }

    // Un nome scritto per intero vale come scelta, se non è ambiguo.
    #lascia() {
        const uguali = this.opzioni.filter(voce => voce.testo === normalizza(this.input.value));
        if (!this.select.value && uguali.length === 1) this.scegli(uguali[0]);
        this.chiudi();
    }

    // Il click sul comune toccato arriva dopo e lo sceglie.
    #esci() {
        if (this.sceltaInCorso) this.uscitaRimandata = true;
        else this.#lascia();
    }

    /** Scorrere l'elenco con il dito, o uscirne con il mouse premuto, non è una scelta. */
    #annullaScelta() {
        this.sceltaInCorso = false;
        if (this.uscitaRimandata) this.#lascia();
    }

    collega() {
        const { input, select } = this;
        input.addEventListener('input', evento => this.#scrivi(evento));
        input.addEventListener('change', evento => evento.stopPropagation());
        input.addEventListener('click', () => { if (this.elenco.hidden) this.apri(Boolean(select.value)); });
        input.addEventListener('focus', () => {
            this.uscitaRimandata = false;
            input.select();
        });
        input.addEventListener('keydown', evento => this.#tasto(evento));
        input.addEventListener('blur', () => this.#esci());
        this.elenco.addEventListener('pointercancel', () => this.#annullaScelta());
        this.elenco.addEventListener('pointerleave', evento => { if (evento.pointerType === 'mouse') this.#annullaScelta(); });
        select.addEventListener('focus', () => input.focus());
        select.addEventListener('change', () => this.sincronizza());
        select.form?.addEventListener('reset', () => setTimeout(() => this.sincronizza()));
        new MutationObserver(() => input.toggleAttribute('aria-invalid', select.hasAttribute('aria-invalid')))
            .observe(select, { attributes: true, attributeFilter: ['aria-invalid'] });
        new MutationObserver(() => this.rileggi()).observe(select, { childList: true });
        this.rileggi();
    }
}

/**
 * Collega il campo con ricerca a un <select> di comuni.
 *
 * @param {HTMLSelectElement} select scelta d'origine, che resta nel documento
 * @param {{segnaposto?: string, segnapostoRicerca?: string}} [opzioni] testo mostrato nel campo vuoto e, se diverso,
 *     quello mostrato con l'elenco aperto: un filtro vuoto dice «Tutti», ma appena lo si apre invita a scrivere; chiuso
 *     l'elenco, anche con Esc, torna il primo
 */
export function collegaCampoComune(select, { segnaposto = 'Scrivi o scegli il comune', segnapostoRicerca = segnaposto } = {}) {
    if (select.dataset.campoComuneAttivo) return;
    select.dataset.campoComuneAttivo = 'true';
    new CampoComune(select, { segnaposto, segnapostoRicerca }).collega();
}

/** Trasforma ogni select[data-campo-comune] dentro la radice in un campo con ricerca. */
export function collegaCampiComune(radice = document) {
    for (const select of radice.querySelectorAll('select[data-campo-comune]')) collegaCampoComune(select);
}
