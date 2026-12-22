import { icona } from './dom.js';
import {
    apriPannello, chiudiPannello, creaPannello, nascondiOriginale, nuovoId, osservaValore, scriviValore,
    testoEtichetta
} from './pannello-scelta.js';

/**
 * Menu a tendina di PICUS al posto di quello del sistema operativo, sul modello «select-only combobox» di WAI-ARIA: il
 * campo è un pulsante con ruolo combobox, le voci un listbox. Il <select> resta nel modulo, nascosto, con nome, valore,
 * validazione ed eventi: chi legge il modulo non vede differenze. Senza JavaScript resta il <select>.
 *
 * Tastiera: frecce, Inizio, Fine, Pagina su e giù per muoversi, Invio o Spazio per scegliere, Esc per chiudere senza
 * cambiare, lettere per saltare alla voce che inizia così. Dopo un cambio di voci o di valore fatto dal codice il
 * componente si aggiorna da solo; l'evento «selettore:aggiorna» sul <select> lo forza.
 */

const TASTI_APERTURA = new Set(['ArrowDown', 'ArrowUp', 'Enter', ' ', 'Home', 'End']);
const PASSO_PAGINA = 8;

class Selettore {

    constructor(select) {
        this.select = select;
        this.documento = select.ownerDocument;
        this.voci = [];
        this.attiva = -1;
        this.ricerca = '';
        this.timerRicerca = 0;
        this.riposiziona = null;
        this.costruisci();
    }

    costruisci() {
        const { select, documento } = this;
        const campo = documento.createElement('button');
        campo.type = 'button';
        // Le classi del <select> (form-control e quelle del contesto) passano al campo, che così prende lo stesso aspetto.
        campo.className = `sel-campo ${select.className}`.trim();
        campo.setAttribute('role', 'combobox');
        campo.setAttribute('aria-haspopup', 'listbox');
        campo.setAttribute('aria-expanded', 'false');
        const valore = documento.createElement('span');
        valore.className = 'sel-valore';
        campo.append(valore, icona('chevron', 'icon sel-freccia', documento));
        this.campo = campo;
        this.valore = valore;

        const titolo = testoEtichetta(select) || 'Scegli';
        this.parti = creaPannello(documento, { titolo });
        const elenco = documento.createElement('ul');
        elenco.className = 'sel-elenco';
        elenco.id = nuovoId('sel-elenco');
        elenco.setAttribute('role', 'listbox');
        elenco.setAttribute('aria-label', titolo);
        elenco.tabIndex = -1;
        this.parti.pannello.append(elenco);
        this.elenco = elenco;
        campo.setAttribute('aria-controls', elenco.id);
        if (titolo) campo.setAttribute('aria-label', titolo);
        const descrizione = select.getAttribute('aria-describedby');
        if (descrizione) campo.setAttribute('aria-describedby', descrizione);

        select.after(campo);
        nascondiOriginale(select, () => campo, () => {
            campo.focus();
            this.apri();
        });
        this.collega();
        this.aggiornaVoci();
        this.aggiornaAttributi();
    }

    collega() {
        const { select, campo, elenco } = this;
        campo.addEventListener('click', () => (this.aperto() ? this.chiudi() : this.apri()));
        campo.addEventListener('keydown', evento => this.tastoCampo(evento));
        // Il fuoco resta sul campo anche a menu aperto (la voce attiva è in aria-activedescendant): premere nel pannello
        // non lo sposta, altrimenti il campo lo perderebbe prima del clic e il menu si chiuderebbe senza scegliere.
        this.parti.pannello.addEventListener('mousedown', evento => evento.preventDefault());
        campo.addEventListener('blur', evento => {
            const verso = evento.relatedTarget;
            if (this.aperto() && !(verso && this.parti.pannello.contains(verso))) this.chiudi();
        });
        elenco.addEventListener('click', evento => {
            const voce = evento.target.closest?.('[role="option"]');
            if (!voce || voce.getAttribute('aria-disabled') === 'true') return;
            this.scegli(Number(voce.dataset.indice));
        });
        elenco.addEventListener('pointermove', evento => {
            const voce = evento.target.closest?.('[role="option"]');
            if (voce && voce.getAttribute('aria-disabled') !== 'true') this.evidenzia(Number(voce.dataset.indice), false);
        });
        elenco.addEventListener('keydown', evento => this.tastoAperto(evento));
        select.addEventListener('change', () => this.aggiornaValore());
        select.addEventListener('selettore:aggiorna', () => {
            this.aggiornaVoci();
            this.aggiornaAttributi();
        });
        select.form?.addEventListener('reset', () => setTimeout(() => this.aggiornaValore()));
        osservaValore(select, () => this.aggiornaValore(), ['value', 'selectedIndex']);
        const Osservatore = this.documento.defaultView?.MutationObserver;
        if (Osservatore) {
            new Osservatore(() => this.aggiornaVoci()).observe(select, { childList: true, subtree: true, characterData: true, attributes: true, attributeFilter: ['disabled', 'label', 'selected'] });
            new Osservatore(() => this.aggiornaAttributi()).observe(select, { attributes: true, attributeFilter: ['disabled', 'aria-invalid', 'required', 'aria-describedby', 'hidden'] });
        }
    }

    aperto() {
        return this.campo.getAttribute('aria-expanded') === 'true';
    }

    /** Ricostruisce le voci dalle <option>, con i gruppi delle <optgroup> come titoli non sceglibili. */
    aggiornaVoci() {
        const { select, documento, elenco } = this;
        this.voci = [...select.options];
        const righe = [];
        let gruppo = null;
        this.voci.forEach((opzione, indice) => {
            const contenitore = opzione.parentElement?.tagName === 'OPTGROUP' ? opzione.parentElement : null;
            if (contenitore && contenitore !== gruppo) {
                const titolo = documento.createElement('li');
                titolo.className = 'sel-gruppo';
                titolo.setAttribute('role', 'presentation');
                titolo.textContent = contenitore.label;
                righe.push(titolo);
            }
            gruppo = contenitore;
            const voce = documento.createElement('li');
            voce.className = 'sel-voce';
            voce.id = `${elenco.id}-${indice}`;
            voce.setAttribute('role', 'option');
            voce.dataset.indice = String(indice);
            const testo = documento.createElement('span');
            testo.textContent = opzione.textContent;
            if (opzione.dataset.descrizione) {
                const descrizione = documento.createElement('small');
                descrizione.textContent = opzione.dataset.descrizione;
                testo.append(descrizione);
            }
            voce.append(testo, icona('check', 'icon', documento));
            if (opzione.disabled || contenitore?.disabled) voce.setAttribute('aria-disabled', 'true');
            righe.push(voce);
        });
        elenco.replaceChildren(...righe);
        this.aggiornaValore();
    }

    aggiornaValore() {
        const { select, valore, elenco } = this;
        const indice = select.selectedIndex;
        const scelta = select.options[indice];
        valore.textContent = scelta ? scelta.textContent : '';
        valore.classList.toggle('sel-vuoto', !scelta || scelta.value === '');
        for (const voce of elenco.querySelectorAll('[role="option"]')) {
            voce.setAttribute('aria-selected', String(Number(voce.dataset.indice) === indice));
        }
        this.riposiziona?.();
    }

    aggiornaAttributi() {
        const { select, campo } = this;
        campo.disabled = select.disabled;
        campo.hidden = select.hidden;
        const invalido = select.getAttribute('aria-invalid');
        if (invalido) campo.setAttribute('aria-invalid', invalido);
        else campo.removeAttribute('aria-invalid');
        campo.toggleAttribute('aria-required', select.required);
        if (select.required) campo.setAttribute('aria-required', 'true');
        const descrizione = select.getAttribute('aria-describedby');
        if (descrizione) campo.setAttribute('aria-describedby', descrizione);
        if (select.disabled && this.aperto()) this.chiudi();
    }

    apri(dove = null) {
        if (this.campo.disabled || this.aperto()) return;
        this.campo.setAttribute('aria-expanded', 'true');
        this.riposiziona = apriPannello(this.parti, this.campo, ({ riporta = false } = {}) => this.chiudi({ riporta }));
        const scelta = this.select.selectedIndex;
        const partenza = dove === 'fine' ? this.ultimaAbilitata()
            : dove === 'inizio' ? this.primaAbilitata()
                : this.abilitata(scelta) ? scelta : this.primaAbilitata();
        this.evidenzia(partenza);
    }

    chiudi({ riporta = false } = {}) {
        if (!this.aperto()) return;
        this.campo.setAttribute('aria-expanded', 'false');
        this.campo.removeAttribute('aria-activedescendant');
        chiudiPannello(this.parti);
        this.riposiziona = null;
        if (riporta || this.parti.pannello.contains(this.documento.activeElement)) this.campo.focus();
    }

    scegli(indice) {
        if (!this.abilitata(indice)) return;
        const opzione = this.voci[indice];
        this.chiudi({ riporta: true });
        if (!scriviValore(this.select, opzione.value)) this.aggiornaValore();
    }

    abilitata(indice) {
        const opzione = this.voci[indice];
        return Boolean(opzione) && !opzione.disabled && !(opzione.parentElement?.tagName === 'OPTGROUP' && opzione.parentElement.disabled);
    }

    primaAbilitata() {
        return this.voci.findIndex((_, indice) => this.abilitata(indice));
    }

    ultimaAbilitata() {
        for (let indice = this.voci.length - 1; indice >= 0; indice--) if (this.abilitata(indice)) return indice;
        return -1;
    }

    /** La voce abilitata più vicina partendo da {@code indice} nella direzione indicata, senza uscire dall'elenco. */
    vicina(indice, passo) {
        let corrente = indice;
        let trovata = indice;
        for (let restanti = Math.abs(passo); restanti > 0;) {
            corrente += Math.sign(passo);
            if (corrente < 0 || corrente >= this.voci.length) break;
            if (this.abilitata(corrente)) {
                trovata = corrente;
                restanti--;
            }
        }
        return trovata;
    }

    evidenzia(indice, scorri = true) {
        if (indice < 0) return;
        this.attiva = indice;
        const voce = this.elenco.querySelector(`[data-indice="${indice}"]`);
        for (const altra of this.elenco.querySelectorAll('.sel-voce.attiva')) altra.classList.remove('attiva');
        if (!voce) return;
        voce.classList.add('attiva');
        this.campo.setAttribute('aria-activedescendant', voce.id);
        if (scorri) voce.scrollIntoView?.({ block: 'nearest' });
    }

    /** Lettere scritte di seguito: salta alla prima voce che inizia così, dopo quella attiva. */
    cerca(lettera) {
        clearTimeout(this.timerRicerca);
        this.ricerca += lettera.toLocaleLowerCase('it-IT');
        this.timerRicerca = setTimeout(() => { this.ricerca = ''; }, 600);
        const partenza = this.ricerca.length === 1 ? this.attiva + 1 : this.attiva;
        const totale = this.voci.length;
        for (let passo = 0; passo < totale; passo++) {
            const indice = (Math.max(partenza, 0) + passo) % totale;
            if (this.abilitata(indice) && this.voci[indice].textContent.trim().toLocaleLowerCase('it-IT').startsWith(this.ricerca)) {
                return indice;
            }
        }
        return -1;
    }

    tastoCampo(evento) {
        const { key } = evento;
        if (!this.aperto()) {
            if (key.length === 1 && key !== ' ' && !evento.ctrlKey && !evento.metaKey && !evento.altKey) {
                const trovata = this.cerca(key);
                if (trovata >= 0) {
                    evento.preventDefault();
                    this.apri();
                    this.evidenzia(trovata);
                }
                return;
            }
            if (!TASTI_APERTURA.has(key)) return;
            evento.preventDefault();
            this.apri(key === 'Home' ? 'inizio' : key === 'End' ? 'fine' : null);
            return;
        }
        this.tastoAperto(evento);
    }

    tastoAperto(evento) {
        const { key } = evento;
        const mosse = {
            ArrowDown: () => this.vicina(this.attiva, 1),
            ArrowUp: () => this.vicina(this.attiva, -1),
            PageDown: () => this.vicina(this.attiva, PASSO_PAGINA),
            PageUp: () => this.vicina(this.attiva, -PASSO_PAGINA),
            Home: () => this.primaAbilitata(),
            End: () => this.ultimaAbilitata()
        };
        if (key === 'ArrowUp' && evento.altKey) {
            evento.preventDefault();
            this.scegli(this.attiva);
        } else if (mosse[key]) {
            evento.preventDefault();
            this.evidenzia(mosse[key]());
        } else if (key === 'Enter' || (key === ' ' && !this.ricerca)) {
            evento.preventDefault();
            this.scegli(this.attiva);
        } else if (key === 'Escape') {
            evento.preventDefault();
            evento.stopPropagation();
            this.chiudi({ riporta: true });
        } else if (key === 'Tab') {
            this.chiudi();
        } else if (key.length === 1 && !evento.ctrlKey && !evento.metaKey && !evento.altKey) {
            const trovata = this.cerca(key);
            if (trovata >= 0) {
                evento.preventDefault();
                this.evidenzia(trovata);
            }
        }
    }
}

/**
 * I <select> che restano come sono: gruppi di scelte, comuni con ricerca (anche quelli che il codice collega senza
 * data-campo-comune), scelte multiple o elenchi aperti.
 */
const ESCLUSI = '[data-scelte], [data-campo-comune], [data-campo-comune-attivo], .comune-origine, [multiple], '
    + '[size]:not([size="0"]):not([size="1"]), [data-nativo]';
const collegati = new WeakSet();

/** Arricchisce un <select>; uno già arricchito, o da lasciare nativo, resta com'è. */
export function collegaSelettore(select) {
    if (collegati.has(select) || select.matches(ESCLUSI)) return null;
    collegati.add(select);
    return new Selettore(select);
}

/** Arricchisce ogni <select> dentro la radice, la radice compresa. */
export function collegaSelettori(radice) {
    if (radice.matches?.('select')) collegaSelettore(radice);
    for (const select of radice.querySelectorAll?.('select') ?? []) collegaSelettore(select);
}
