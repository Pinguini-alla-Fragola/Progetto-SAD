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
    const id = select.id || 'comune-' + ++progressivo;
    const etichetta = document.querySelector(`label[for="${id}"]`) ?? select.closest('label');

    const box = document.createElement('div');
    box.className = 'comune-box';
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
    const elenco = document.createElement('ul');
    elenco.id = id + '-elenco';
    elenco.className = 'comune-elenco';
    elenco.setAttribute('role', 'listbox');
    elenco.setAttribute('aria-label', 'Comuni');
    elenco.hidden = true;
    const stato = document.createElement('span');
    stato.className = 'sr-only';
    stato.setAttribute('role', 'status');
    box.append(input, elenco, stato);
    select.before(box);
    if (etichetta) etichetta.htmlFor = input.id;
    select.classList.add('comune-origine');
    select.tabIndex = -1;
    select.setAttribute('aria-hidden', 'true');

    let opzioni = [];
    let visibili = [];
    let attivo = -1;
    /** Testo scritto per cercare e non ancora diventato una scelta: nuove opzioni non lo cancellano. */
    let bozza = false;
    /**
     * Pressione iniziata su un comune e non ancora diventata un click. Su iPhone il tocco toglie il focus al campo prima
     * del click: finché vale, l'uscita dal campo non chiude l'elenco, altrimenti il click cadrebbe sotto l'elenco.
     */
    let sceltaInCorso = false;
    /** Il campo ha perso il focus durante la pressione: se il click non arriva, l'uscita si completa poi. */
    let uscitaRimandata = false;

    function chiudi() {
        sceltaInCorso = false;
        uscitaRimandata = false;
        elenco.hidden = true;
        attivo = -1;
        input.placeholder = segnaposto;
        input.setAttribute('aria-expanded', 'false');
        input.removeAttribute('aria-activedescendant');
    }

    function evidenzia(indice) {
        if (!visibili.length) return;
        attivo = (indice + visibili.length) % visibili.length;
        for (const [i, nodo] of [...elenco.children].entries()) nodo.setAttribute('aria-selected', String(i === attivo));
        const nodo = elenco.children[attivo];
        input.setAttribute('aria-activedescendant', nodo.id);
        nodo.scrollIntoView({ block: 'nearest' });
    }

    function scegli(voce, avvisa = true) {
        bozza = false;
        select.value = voce?.codice ?? '';
        input.value = voce?.nome ?? '';
        input.title = voce ? [voce.nome, voce.territorio].filter(Boolean).join(' · ') : '';
        chiudi();
        if (avvisa) {
            input.removeAttribute('aria-invalid');
            select.dispatchEvent(new Event('change', { bubbles: true }));
        }
    }

    function apri(tutti = false) {
        const ricerca = tutti ? '' : normalizza(input.value);
        visibili = opzioni.filter(voce => voce.testo.includes(ricerca))
            .sort((a, b) => Number(b.testo.startsWith(ricerca)) - Number(a.testo.startsWith(ricerca)));
        elenco.replaceChildren(...visibili.map((voce, i) => {
            const nodo = document.createElement('li');
            nodo.id = `${elenco.id}-${i}`;
            nodo.setAttribute('role', 'option');
            nodo.setAttribute('aria-selected', 'false');
            const nome = document.createElement('strong');
            nome.textContent = voce.nome;
            const territorio = document.createElement('span');
            territorio.textContent = voce.territorio;
            nodo.append(nome, territorio);
            // Sul computer annullare pointerdown tiene il focus nel campo; su iPhone il campo lo perde comunque.
            nodo.addEventListener('pointerdown', evento => {
                sceltaInCorso = true;
                evento.preventDefault();
            });
            nodo.addEventListener('click', () => scegli(voce));
            return nodo;
        }));
        if (!visibili.length) {
            const vuoto = document.createElement('li');
            vuoto.className = 'comune-vuoto';
            vuoto.textContent = 'Nessun comune trovato';
            elenco.append(vuoto);
        }
        stato.textContent = visibili.length === 1 ? '1 comune' : visibili.length + ' comuni';
        elenco.hidden = false;
        input.placeholder = segnapostoRicerca;
        input.setAttribute('aria-expanded', 'true');
        attivo = -1;
        input.removeAttribute('aria-activedescendant');
    }

    function esci() {
        // Un nome scritto per intero vale come scelta, se non è ambiguo.
        const uguali = opzioni.filter(voce => voce.testo === normalizza(input.value));
        if (!select.value && uguali.length === 1) scegli(uguali[0]);
        chiudi();
    }

    /** Scorrere l'elenco con il dito, o uscirne con il mouse premuto, non è una scelta. */
    function annullaScelta() {
        sceltaInCorso = false;
        if (uscitaRimandata) esci();
    }

    function sincronizza() {
        const voce = opzioni.find(opzione => opzione.codice === select.value);
        if (voce || !select.value) scegli(voce, false);
    }

    input.addEventListener('input', evento => {
        evento.stopPropagation();
        bozza = true;
        if (select.value) {
            select.value = '';
            select.dispatchEvent(new Event('input', { bubbles: true }));
        }
        apri();
        if (input.value.trim()) evidenzia(0);
    });
    input.addEventListener('change', evento => evento.stopPropagation());
    input.addEventListener('click', () => { if (elenco.hidden) apri(Boolean(select.value)); });
    input.addEventListener('focus', () => {
        uscitaRimandata = false;
        input.select();
    });
    input.addEventListener('keydown', evento => {
        sceltaInCorso = false;
        const aperto = !elenco.hidden;
        if (evento.key === 'ArrowDown' || evento.key === 'ArrowUp') {
            evento.preventDefault();
            if (!aperto) apri(Boolean(select.value));
            // Senza una voce evidenziata, Freccia giù parte dalla prima e Freccia su dall'ultima.
            const passo = evento.key === 'ArrowDown' ? 1 : -1;
            evidenzia(attivo < 0 ? Math.min(passo, 0) : attivo + passo);
        } else if (evento.key === 'Enter' && aperto) {
            evento.preventDefault();
            if (visibili[attivo]) scegli(visibili[attivo]);
        } else if (evento.key === 'Escape' && aperto) {
            evento.preventDefault();
            evento.stopPropagation();
            sincronizza();
            chiudi();
        }
    });
    input.addEventListener('blur', () => {
        // Il click sul comune toccato arriva dopo e lo sceglie.
        if (sceltaInCorso) uscitaRimandata = true;
        else esci();
    });
    elenco.addEventListener('pointercancel', annullaScelta);
    elenco.addEventListener('pointerleave', evento => { if (evento.pointerType === 'mouse') annullaScelta(); });
    select.addEventListener('focus', () => input.focus());
    select.addEventListener('change', sincronizza);
    select.form?.addEventListener('reset', () => setTimeout(sincronizza));
    new MutationObserver(() => input.toggleAttribute('aria-invalid', select.hasAttribute('aria-invalid')))
        .observe(select, { attributes: true, attributeFilter: ['aria-invalid'] });
    // Con nuove opzioni chi sta scrivendo tiene il suo testo e i suggerimenti aperti seguono le opzioni nuove.
    const rileggi = () => {
        opzioni = leggiOpzioni(select);
        if (!bozza || select.value) {
            sincronizza();
        } else if (!elenco.hidden) {
            // La voce evidenziata con la tastiera resta quella, se c'è ancora: Invio sceglie ciò che si vede.
            const evidenziata = visibili[attivo]?.codice;
            apri();
            const ritrovata = visibili.findIndex(voce => voce.codice === evidenziata);
            if (ritrovata >= 0) evidenzia(ritrovata);
            else if (input.value.trim()) evidenzia(0);
        }
    };
    new MutationObserver(rileggi).observe(select, { childList: true });
    rileggi();
}

/** Trasforma ogni select[data-campo-comune] dentro la radice in un campo con ricerca. */
export function collegaCampiComune(radice = document) {
    for (const select of radice.querySelectorAll('select[data-campo-comune]')) collegaCampoComune(select);
}
