/**
 * DOM minimo condiviso dai test dei moduli dell'interfaccia: nodi con figli, attributi, classi, eventi
 * e una ricerca per selettori semplici (tag, #id, .classe, [attributo], [attributo="valore"], :not(...)
 * e discendenti separati da spazi). Copre ciò che usano i moduli, non l'intero standard.
 */
const camel = nome => nome.replace(/-([a-z])/g, (_, c) => c.toUpperCase());

function parteCorrisponde(nodo, parte) {
    let resto = parte;
    const negazioni = [];
    resto = resto.replace(/:not\(([^)]*)\)/g, (_, interno) => { negazioni.push(interno); return ''; });
    const attributi = [];
    resto = resto.replace(/\[([^\]=]+)(?:=["']?([^"'\]]*)["']?)?\]/g, (_, nome, valore) => {
        attributi.push([nome, valore]);
        return '';
    });
    const [, tag = '', resti = ''] = resto.match(/^([a-zA-Z][\w-]*)?(.*)$/) ?? [];
    if (tag && nodo.tagName?.toLowerCase() !== tag.toLowerCase()) return false;
    for (const token of resti.match(/[#.][\w-]+/g) ?? []) {
        if (token[0] === '#' && nodo.id !== token.slice(1)) return false;
        if (token[0] === '.' && !nodo.classList?.contains(token.slice(1))) return false;
    }
    for (const [nome, valore] of attributi) {
        let attuale = nodo.getAttribute?.(nome);
        if (attuale == null && nome.startsWith('data-')) attuale = nodo.dataset?.[camel(nome.slice(5))];
        if (attuale == null && nome in nodo && nodo[nome] !== '' && nodo[nome] != null) attuale = String(nodo[nome]);
        if (attuale == null) return false;
        if (valore !== undefined && String(attuale) !== valore) return false;
    }
    return negazioni.every(negato => !parteCorrisponde(nodo, negato));
}

export class NodoFinto {
    children = [];
    attributes = new Map();
    dataset = {};
    eventi = {};
    hidden = false;
    disabled = false;
    required = false;
    value = '';
    tabIndex = 0;
    parentElement = null;
    _testo = '';
    classList = {
        set: new Set(),
        add: (...classi) => classi.forEach(c => this.classList.set.add(c)),
        remove: (...classi) => classi.forEach(c => this.classList.set.delete(c)),
        toggle: (classe, forza) => {
            const attiva = forza === undefined ? !this.classList.set.has(classe) : Boolean(forza);
            if (attiva) this.classList.set.add(classe);
            else this.classList.set.delete(classe);
            return attiva;
        },
        contains: classe => this.classList.set.has(classe)
    };

    constructor(tag = 'div', { id = null, classe = '' } = {}) {
        this.tagName = tag.toUpperCase();
        this.id = id;
        if (classe) this.className = classe;
    }

    set className(valore) { this.classList.set = new Set(String(valore || '').split(/\s+/).filter(Boolean)); }
    get className() { return [...this.classList.set].join(' '); }
    set textContent(valore) { this._testo = String(valore ?? ''); this.children = []; }
    get textContent() { return this._testo + this.children.map(figlio => figlio.textContent ?? '').join(''); }

    append(...nodi) {
        for (const nodo of nodi) {
            if (nodo == null) continue;
            const figlio = typeof nodo === 'object' ? nodo : Object.assign(new NodoFinto('#text'), { _testo: String(nodo) });
            // Come nel DOM, un nodo già inserito altrove si sposta.
            if (figlio.parentElement && figlio.parentElement !== this) figlio.remove?.();
            figlio.parentElement = this;
            this.children.push(figlio);
        }
    }
    /** Inserisce i nodi subito prima di questo, nello stesso genitore. */
    before(...nodi) {
        const genitore = this.parentElement;
        if (!genitore) return;
        const indice = genitore.children.indexOf(this);
        for (const nodo of nodi) {
            nodo.remove?.();
            nodo.parentElement = genitore;
        }
        genitore.children.splice(indice, 0, ...nodi);
    }
    get firstElementChild() { return this._primoFiglio ?? this.children.find(figlio => figlio.tagName !== '#TEXT') ?? null; }
    set firstElementChild(nodo) { this._primoFiglio = nodo; }
    get lastElementChild() { return this.children.findLast(figlio => figlio.tagName !== '#TEXT') ?? null; }
    /** Le opzioni di un select, come HTMLSelectElement.options. */
    get options() { return this._opzioni ?? this.discendenti().filter(figlio => figlio.tagName === 'OPTION'); }
    set options(valore) { this._opzioni = valore; }
    select() {}
    prepend(...nodi) {
        for (const nodo of [...nodi].reverse()) {
            nodo.parentElement = this;
            this.children.unshift(nodo);
        }
    }
    add(opzione) { this.append(opzione); }
    replaceChildren(...nodi) { this.children = []; this._testo = ''; this.append(...nodi); }
    remove() {
        if (this.parentElement) this.parentElement.children = this.parentElement.children.filter(c => c !== this);
        this.parentElement = null;
    }
    contains(nodo) { return this === nodo || this.children.some(figlio => figlio.contains?.(nodo)); }

    setAttribute(nome, valore) {
        this.attributes.set(nome, String(valore));
        // Come nel browser, l'attributo class e le classi dell'elemento sono la stessa cosa.
        if (nome === 'class') this.className = valore;
    }
    getAttribute(nome) { return this.attributes.get(nome) ?? null; }
    hasAttribute(nome) { return this.attributes.has(nome); }
    removeAttribute(nome) { this.attributes.delete(nome); }
    toggleAttribute(nome, attivo = !this.attributes.has(nome)) {
        if (attivo) this.attributes.set(nome, '');
        else this.attributes.delete(nome);
        return attivo;
    }

    addEventListener(tipo, fn) { (this.eventi[tipo] ??= []).push(fn); }
    removeEventListener(tipo, fn) { this.eventi[tipo] = (this.eventi[tipo] ?? []).filter(f => f !== fn); }
    /** Esegue gli ascoltatori in ordine attendendo ciascuno: utile per i gestori asincroni. */
    async dispatch(tipo, evento = {}) {
        evento.preventDefault ??= () => {};
        for (const fn of this.eventi[tipo] || []) await fn(evento);
    }
    dispatchEvent(evento) {
        for (const fn of this.eventi[evento.type] || []) fn(evento);
        return true;
    }

    focus() {
        if (globalThis.document && typeof globalThis.document === 'object') globalThis.document.activeElement = this;
    }
    /** Apre il dialog e lo registra in document._dialog, così il test può ritrovarlo. */
    showModal() {
        this.open = true;
        if (globalThis.document && typeof globalThis.document === 'object') globalThis.document._dialog = this;
    }
    closest() { return null; }
    scrollIntoView() {}

    matches(selettore) { return parteCorrisponde(this, selettore.trim()); }
    querySelectorAll(selettore) {
        return selettore.split(',').flatMap(alternativa => {
            const parti = alternativa.trim().split(/\s+/);
            let correnti = [this];
            for (const parte of parti) {
                correnti = correnti.flatMap(nodo => nodo.discendenti().filter(d => d.matches?.(parte)));
            }
            return correnti;
        });
    }
    querySelector(selettore) { return this.querySelectorAll(selettore)[0] ?? null; }
    discendenti() {
        return this.children.flatMap(figlio => [figlio, ...(figlio.discendenti?.() ?? [])]);
    }

    /** Messaggio di validità dei campi, come HTMLInputElement.setCustomValidity e validationMessage. */
    validationMessage = '';
    setCustomValidity(messaggio) { this.validationMessage = String(messaggio); }
}


/** Come new Option(testo, valore) del browser. */
export class OpzioneFinta extends NodoFinto {
    constructor(testo = '', valore = testo) {
        super('option');
        this.textContent = testo;
        this.value = valore;
    }
}

/**
 * MutationObserver ridotto: per {@code childList} avvisa dopo ogni append o replaceChildren del nodo osservato; gli
 * altri cambi non li segue.
 */
export class OsservatoreFinto {
    constructor(avvisa) { this.avvisa = avvisa; }

    observe(nodo, { childList = false } = {}) {
        if (!childList) return;
        for (const metodo of ['append', 'replaceChildren']) {
            const originale = nodo[metodo].bind(nodo);
            nodo[metodo] = (...nodi) => {
                originale(...nodi);
                this.avvisa([]);
            };
        }
    }

    disconnect() {}
}
