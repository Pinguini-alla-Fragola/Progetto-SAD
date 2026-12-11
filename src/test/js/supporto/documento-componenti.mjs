/**
 * Documento finto per i componenti che costruiscono il proprio DOM (menu a tendina e calendari di PICUS): crea
 * elementi, li inserisce dopo altri, risale ai genitori con closest e tiene il fuoco. Si appoggia a dom-finto.mjs.
 */
import { NodoFinto } from './dom-finto.mjs';

export class ElementoFinto extends NodoFinto {
    /** Come nel browser, removeProperty prende il nome CSS (max-height) e toglie la proprietà dello stile (maxHeight). */
    style = { removeProperty: nome => { delete this.style[nome.replace(/-([a-z])/g, (_, lettera) => lettera.toUpperCase())]; } };
    offsetHeight = 200;
    offsetWidth = 240;

    constructor(tag, documento) {
        super(tag);
        this.ownerDocument = documento;
        delete this.tabIndex;
    }

    /** Come nel browser, tabIndex e l'attributo tabindex sono la stessa cosa. */
    get tabIndex() { return Number(this.getAttribute('tabindex') ?? 0); }

    set tabIndex(valore) { this.setAttribute('tabindex', valore); }

    /** Accetta anche un elenco di selettori separati da virgole. */
    matches(selettore) { return selettore.split(',').some(parte => super.matches(parte)); }

    /** Inserisce i nodi subito dopo questo, nello stesso genitore. */
    after(...nodi) {
        const genitore = this.parentElement;
        const indice = genitore.children.indexOf(this);
        for (const nodo of nodi) {
            nodo.remove?.();
            nodo.parentElement = genitore;
        }
        genitore.children.splice(indice + 1, 0, ...nodi);
    }

    closest(selettore) {
        for (let nodo = this; nodo; nodo = nodo.parentElement) if (nodo.matches?.(selettore)) return nodo;
        return null;
    }

    getBoundingClientRect() {
        return { top: 100, bottom: 146, left: 20, right: 300, width: 280, height: 46 };
    }

    focus() {
        const precedente = this.ownerDocument.activeElement;
        this.ownerDocument.activeElement = this;
        precedente?.dispatchEvent?.({ type: 'blur', relatedTarget: this });
    }

    /** Un clic come nel browser: gli ascoltatori dell'elemento e poi quelli dei genitori, con il target. */
    clic() {
        if (this.disabled) return;
        const evento = { type: 'click', target: this, preventDefault() {}, stopPropagation() {} };
        for (let nodo = this; nodo; nodo = nodo.parentElement) nodo.dispatchEvent(evento);
    }

    /**
     * Una pressione del mouse come nel browser: prima il mousedown, che risale ai genitori; se nessuno lo annulla il
     * fuoco passa al primo antenato che lo riceve (o al body) e il blur parte quando il fuoco non è ancora arrivato,
     * con i microtask che girano in mezzo. Il clic arriva solo se al rilascio l'elemento si vede ancora.
     */
    async premi() {
        if (this.disabled) return;
        const documento = this.ownerDocument;
        const giu = {
            type: 'mousedown', target: this, button: 0, defaultPrevented: false,
            preventDefault() { this.defaultPrevented = true; },
            stopPropagation() {}
        };
        for (let nodo = this; nodo; nodo = nodo.parentElement) nodo.dispatchEvent(giu);
        if (!giu.defaultPrevented) {
            const verso = this.closest('button, input, select, textarea, [tabindex]');
            const precedente = documento.activeElement;
            if (verso !== precedente) {
                documento.activeElement = documento.body;
                precedente?.dispatchEvent?.({ type: 'blur', relatedTarget: verso });
                await Promise.resolve();
                documento.activeElement = verso ?? documento.body;
            }
        }
        for (let nodo = this; nodo; nodo = nodo.parentElement) if (nodo.hidden) return;
        this.clic();
    }

    /** Un tasto premuto sull'elemento, che risale ai genitori come nel browser. */
    tasto(key, altro = {}) {
        let fermato = false;
        const evento = {
            type: 'keydown', key, target: this, defaultPrevented: false, ...altro,
            preventDefault() { this.defaultPrevented = true; },
            stopPropagation() { fermato = true; }
        };
        for (let nodo = this; nodo && !fermato; nodo = nodo.parentElement) nodo.dispatchEvent(evento);
        return evento;
    }
}

/** Un <select> con selectedIndex e value come nel browser, sul prototipo (così si possono osservare). */
export class SelectFinto extends ElementoFinto {
    constructor(documento) {
        super('select', documento);
        delete this.value;
        this._indice = null;
    }

    get selectedIndex() {
        const opzioni = this.options;
        if (this._indice !== null && this._indice < opzioni.length) return this._indice;
        return opzioni.length ? 0 : -1;
    }

    set selectedIndex(indice) { this._indice = indice; }

    get value() { return this.options[this.selectedIndex]?.value ?? ''; }

    set value(valore) { this._indice = this.options.findIndex(opzione => opzione.value === valore); }
}

/** Un <input> di tipo data con min e max che riflettono gli attributi. */
export class InputFinto extends ElementoFinto {
    readOnly = false;

    constructor(documento, type) {
        super('input', documento);
        this.type = type;
        delete this.value;
        this._valore = '';
    }

    get value() { return this._valore; }

    set value(valore) { this._valore = String(valore ?? ''); }

    get min() { return this.getAttribute('min') ?? ''; }

    set min(valore) { this.setAttribute('min', valore); }

    get max() { return this.getAttribute('max') ?? ''; }

    set max(valore) { this.setAttribute('max', valore); }
}

/** {@return un documento con body, finestra larga (il pannello si apre sotto il campo) e createElement} */
export function creaDocumento({ telefono = false } = {}) {
    const ascoltatori = {};
    const documento = {
        activeElement: null,
        createElement: tag => new ElementoFinto(tag, documento),
        createElementNS: (_, tag) => new ElementoFinto(tag, documento),
        addEventListener: (tipo, fn) => { (ascoltatori[tipo] ??= []).push(fn); },
        removeEventListener: (tipo, fn) => { ascoltatori[tipo] = (ascoltatori[tipo] ?? []).filter(f => f !== fn); },
        ascoltatori,
        getElementById: id => documento.body.querySelector(`#${id}`),
        querySelectorAll: selettore => documento.body.querySelectorAll(selettore),
        defaultView: {
            innerWidth: 1280,
            innerHeight: 800,
            matchMedia: () => ({ matches: telefono }),
            ascoltatori: {},
            fotogrammi: [],
            addEventListener(tipo, fn) { (this.ascoltatori[tipo] ??= []).push(fn); },
            removeEventListener(tipo, fn) { this.ascoltatori[tipo] = (this.ascoltatori[tipo] ?? []).filter(f => f !== fn); },
            requestAnimationFrame(fn) { this.fotogrammi.push(fn); },
            /** Lancia l'evento della finestra e poi i fotogrammi richiesti. */
            cambia(tipo) {
                for (const fn of [...(this.ascoltatori[tipo] ?? [])]) fn({ type: tipo });
                const fotogrammi = this.fotogrammi.splice(0);
                return () => { for (const fn of fotogrammi) fn(); };
            }
        }
    };
    documento.body = new ElementoFinto('body', documento);
    return documento;
}

/** {@return un <select> con le voci date ([testo, valore, {disabled}]) dentro un'etichetta nel body} */
export function creaSelect(documento, voci, { etichetta = 'Tipologia', classe = 'form-control' } = {}) {
    const select = new SelectFinto(documento);
    select.className = classe;
    select.setAttribute('aria-label', etichetta);
    for (const [testo, valore, { disabled = false } = {}] of voci) {
        const opzione = new ElementoFinto('option', documento);
        opzione.textContent = testo;
        opzione.value = valore;
        opzione.disabled = disabled;
        select.append(opzione);
    }
    const contenitore = new ElementoFinto('label', documento);
    contenitore.append(select);
    documento.body.append(contenitore);
    return select;
}

/** {@return un campo data (o data e ora) dentro un'etichetta nel body} */
export function creaCampoData(documento, { type = 'date', valore = '', min = null, max = null, etichetta = 'Data di nascita' } = {}) {
    const campo = new InputFinto(documento, type);
    campo.className = 'form-control';
    campo.setAttribute('aria-label', etichetta);
    campo.value = valore;
    if (min) campo.min = min;
    if (max) campo.max = max;
    const contenitore = new ElementoFinto('label', documento);
    contenitore.append(campo);
    documento.body.append(contenitore);
    return campo;
}

/** {@return i tipi degli eventi che il campo ha mandato} */
export function registraEventi(campo) {
    const eventi = [];
    for (const tipo of ['input', 'change']) campo.addEventListener(tipo, () => eventi.push(tipo));
    return eventi;
}
