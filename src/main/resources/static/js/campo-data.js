import { icona } from './dom.js';
import { daIsoAOraDiRoma } from './fuso-roma.js';
import {
    apriPannello, chiudiPannello, creaPannello, nascondiOriginale, nuovoId, osservaValore, scriviValore,
    testoEtichetta
} from './pannello-scelta.js';

/**
 * Campo data di PICUS al posto del calendario del sistema operativo. Si scrive a mano, gg/mm/aaaa (le barre si
 * aggiungono da sole), oppure si sceglie dal calendario che si apre col pulsante accanto: mese con le frecce, anno da un
 * elenco, Oggi e Cancella. Per data e ora (datetime-local) sotto i giorni c'è una riga di orari ogni mezz'ora, come nei
 * calendari di Trenitalia, e la scelta vale con Conferma. Il campo originale resta nel modulo, nascosto, con nome, valore
 * in formato ISO, min, max e validazione: chi legge il modulo non vede differenze.
 *
 * Tastiera nel calendario: frecce per i giorni, Pagina su e giù per i mesi (con Maiusc per gli anni), Inizio e Fine per
 * la settimana, Invio per scegliere, Esc per chiudere. Alt+freccia giù dal campo apre il calendario.
 */

const MESI = ['gennaio', 'febbraio', 'marzo', 'aprile', 'maggio', 'giugno', 'luglio', 'agosto', 'settembre', 'ottobre',
    'novembre', 'dicembre'];
const GIORNI = ['lunedì', 'martedì', 'mercoledì', 'giovedì', 'venerdì', 'sabato', 'domenica'];
const ISO_DATA = /^(\d{4})-(\d{2})-(\d{2})$/;
const ISO_DATA_ORA = /^(\d{4})-(\d{2})-(\d{2})T(\d{2}):(\d{2})/;
/** Giorno, mese e anno con lo stesso separatore fra loro: «14/5/1987», «14.05.87», «14-5-1987», «14 5 1987». */
const DATA_SCRITTA = /^(\d{1,2})([/.\- ])(\d{1,2})\2(\d{4}|\d{2})(?!\d)/;
/** Ore e minuti con due punti o punto: «10:30», «9.05». */
const ORA_SCRITTA = /^(\d{1,2})[:.](\d{2})$/;
/** Fra data e ora: spazi, oppure una virgola o un punto in mezzo, oppure «alle» o «ore» fra spazi. */
const PAROLA_ORA = /^(?:alle|ore)\s/i;
/** Gli orari proposti per data e ora: dalle 7 alle 21:30, ogni mezz'ora. */
const PRIMA_ORA = 7;
const ULTIMA_ORA = 21;
/** Spazio in pixel per il contorno di focus (3 px più 1 di distacco) e il margine dalla barra. */
const MARGINE_FOCUS = 6;
/** Quanti anni prima e dopo oggi offre l'elenco degli anni quando il campo non ha limiti più stretti. */
const ANNI_PRIMA = 120;
const ANNI_DOPO = 20;

const dueCifre = numero => String(numero).padStart(2, '0');
const confronta = (a, b) => (a < b ? -1 : a > b ? 1 : 0);

/** {@return il giorno ISO «aaaa-mm-gg» di anno, mese (1-12) e giorno} */
export const isoGiorno = ({ anno, mese, giorno }) => `${String(anno).padStart(4, '0')}-${dueCifre(mese)}-${dueCifre(giorno)}`;

/** {@return anno, mese e giorno di un giorno ISO, o null se il testo non è un giorno che esiste} */
export function leggiGiorno(iso) {
    const trovato = ISO_DATA.exec(iso ?? '') ?? ISO_DATA_ORA.exec(iso ?? '');
    if (!trovato) return null;
    const [anno, mese, giorno] = trovato.slice(1, 4).map(Number);
    return esiste(anno, mese, giorno) ? { anno, mese, giorno } : null;
}

function esiste(anno, mese, giorno) {
    if (mese < 1 || mese > 12 || giorno < 1) return false;
    return giorno <= giorniDelMese(anno, mese);
}

function giorniDelMese(anno, mese) {
    const data = new Date(0);
    data.setUTCFullYear(anno, mese, 0);
    return data.getUTCDate();
}

/** {@return il giorno spostato di {@code giorni}} */
export function spostaGiorni(giorno, giorni) {
    const data = new Date(0);
    data.setUTCFullYear(giorno.anno, giorno.mese - 1, giorno.giorno + giorni);
    return { anno: data.getUTCFullYear(), mese: data.getUTCMonth() + 1, giorno: data.getUTCDate() };
}

/** {@return lo stesso giorno {@code mesi} mesi dopo (o prima), fermo all'ultimo del mese se quel giorno non c'è} */
export function spostaMesi(giorno, mesi) {
    const totale = giorno.anno * 12 + giorno.mese - 1 + mesi;
    const anno = Math.floor(totale / 12);
    const mese = totale - anno * 12 + 1;
    return { anno, mese, giorno: Math.min(giorno.giorno, giorniDelMese(anno, mese)) };
}

/** {@return 0 per il lunedì, 6 per la domenica} */
function giornoDellaSettimana({ anno, mese, giorno }) {
    const data = new Date(0);
    data.setUTCFullYear(anno, mese - 1, giorno);
    return (data.getUTCDay() + 6) % 7;
}

/** {@return le sei settimane del mese, da lunedì, con i giorni del mese prima e dopo per completarle} */
export function settimaneDelMese(anno, mese) {
    const primo = { anno, mese, giorno: 1 };
    const inizio = spostaGiorni(primo, -giornoDellaSettimana(primo));
    return Array.from({ length: 6 }, (_, settimana) =>
        Array.from({ length: 7 }, (__, giorno) => spostaGiorni(inizio, settimana * 7 + giorno)));
}

/** {@return «14/05/1987», o «15/12/2026 10:30» per data e ora, dal valore ISO del campo; vuoto se non è valido} */
export function testoDaIso(iso, conOra) {
    const giorno = leggiGiorno(iso);
    if (!giorno) return '';
    const data = `${dueCifre(giorno.giorno)}/${dueCifre(giorno.mese)}/${String(giorno.anno).padStart(4, '0')}`;
    if (!conOra) return data;
    const ora = ISO_DATA_ORA.exec(iso);
    return ora ? `${data} ${ora[4]}:${ora[5]}` : data;
}

/**
 * Legge quello che si è scritto nel campo: «14/5/1987», «14.05.87», «15/12/2026 10:30». Un anno di due cifre è di
 * questo secolo se non va oltre dieci anni da oggi, altrimenti del secolo scorso.
 *
 * @returns {string | null} il valore ISO, vuoto se il campo è vuoto, null se il testo non è una data (o un'ora) valida
 */
export function isoDaTesto(testo, conOra, annoAttuale = new Date().getFullYear()) {
    const scritto = testo.trim();
    if (!scritto) return '';
    // Data, separatore e ora si controllano uno dopo l'altro, ciascuno nel suo punto e senza ripetizioni annidate.
    const trovata = DATA_SCRITTA.exec(scritto);
    if (!trovata) return null;
    const [, cifreGiorno, , cifreMese, cifreAnno] = trovata;
    const [giorno, mese] = [Number(cifreGiorno), Number(cifreMese)];
    let anno = Number(cifreAnno);
    if (cifreAnno.length === 2) anno += 2000 + anno <= annoAttuale + 10 ? 2000 : 1900;
    if (!esiste(anno, mese, giorno)) return null;
    const data = isoGiorno({ anno, mese, giorno });
    const resto = scritto.slice(trovata[0].length);
    if (!conOra) return resto ? null : data;
    const ora = ORA_SCRITTA.exec(oraDopoLaData(resto) ?? '');
    if (!ora) return null;
    const [ore, minuti] = [Number(ora[1]), Number(ora[2])];
    if (ore > 23 || minuti > 59) return null;
    return `${data}T${dueCifre(ore)}:${dueCifre(minuti)}`;
}

/** {@return il testo dell'ora dopo la data, tolto il separatore; null se il separatore non è ammesso} */
function oraDopoLaData(resto) {
    const separato = resto.trimStart();
    const spazi = resto.length - separato.length;
    if (separato.startsWith(',') || separato.startsWith('·')) return separato.slice(1).trimStart();
    if (!spazi) return null;
    return PAROLA_ORA.test(separato) ? separato.slice(separato.search(/\s/)).trimStart() : separato;
}

/** {@return le cifre scritte nella forma gg/mm/aaaa hh:mm, con i separatori fino all'ultima cifra} */
export function maschera(cifre, conOra) {
    const pezzi = conOra ? [2, 2, 4, 2, 2] : [2, 2, 4];
    const separatori = ['/', '/', ' ', ':'];
    let resto = cifre.slice(0, pezzi.reduce((somma, lunghezza) => somma + lunghezza, 0));
    let testo = '';
    pezzi.forEach((lunghezza, indice) => {
        if (!resto) return;
        if (indice) testo += separatori[indice - 1];
        testo += resto.slice(0, lunghezza);
        resto = resto.slice(lunghezza);
    });
    return testo;
}

/** {@return gli orari proposti, con quello scelto se cade fuori dalla mezz'ora} */
export function orariProposti(scelto = null) {
    const orari = [];
    for (let ora = PRIMA_ORA; ora <= ULTIMA_ORA; ora++) orari.push(`${dueCifre(ora)}:00`, `${dueCifre(ora)}:30`);
    if (scelto && !orari.includes(scelto)) {
        orari.push(scelto);
        orari.sort(confronta);
    }
    return orari;
}

/** Pixel di una riga di rotella, per i browser che la misurano in righe (Firefox). */
const PIXEL_PER_RIGA = 40;

/**
 * Sposta in orizzontale una riga che scorre di lato quando la rotella gira in verticale, come fa già il trackpad. Lo
 * zoom (Ctrl con la rotella), lo scorrimento già orizzontale e le righe che non scorrono restano al browser.
 */
export function scorriConRotella(riga, evento) {
    const massimo = riga.scrollWidth - riga.clientWidth;
    if (evento.ctrlKey || massimo <= 0 || Math.abs(evento.deltaX) >= Math.abs(evento.deltaY)) return;
    const passo = evento.deltaMode === 1 ? evento.deltaY * PIXEL_PER_RIGA : evento.deltaY;
    evento.preventDefault();
    riga.scrollLeft = Math.min(massimo, Math.max(0, riga.scrollLeft + passo));
}

const oggiDiRoma = () => leggiGiorno(daIsoAOraDiRoma(new Date().toISOString()));

class CampoData {

    constructor(originale, { oggi = oggiDiRoma } = {}) {
        this.originale = originale;
        this.documento = originale.ownerDocument;
        this.conOra = originale.type === 'datetime-local';
        this.oggi = oggi;
        this.vista = 'giorni';
        this.mostrato = null;
        this.focale = null;
        this.scelto = null;
        this.oraScelta = null;
        this.riposiziona = null;
        this.costruisci();
    }

    costruisci() {
        const { originale, documento, conOra } = this;
        const titolo = testoEtichetta(originale) || (conOra ? 'Data e ora' : 'Data');
        this.titolo = titolo;
        const contenitore = documento.createElement('span');
        contenitore.className = 'data-campo';
        const testo = documento.createElement('input');
        testo.type = 'text';
        testo.className = originale.className;
        testo.inputMode = 'numeric';
        testo.autocomplete = 'off';
        testo.spellcheck = false;
        testo.placeholder = conOra ? 'gg/mm/aaaa hh:mm' : 'gg/mm/aaaa';
        testo.setAttribute('aria-label', titolo);
        const aiuto = documento.createElement('span');
        aiuto.className = 'sr-only';
        aiuto.id = nuovoId('data-aiuto');
        aiuto.textContent = conOra ? 'Scrivi giorno, mese, anno e ora, oppure scegli dal calendario.'
            : 'Scrivi giorno, mese e anno, oppure scegli dal calendario.';
        const apri = documento.createElement('button');
        apri.type = 'button';
        apri.className = 'data-apri';
        apri.setAttribute('aria-label', `Scegli dal calendario: ${titolo}`);
        apri.setAttribute('aria-haspopup', 'dialog');
        apri.setAttribute('aria-expanded', 'false');
        apri.append(icona('calendar', 'icon', documento));
        contenitore.append(testo, apri, aiuto);
        originale.after(contenitore);
        nascondiOriginale(originale, () => testo);
        Object.assign(this, { contenitore, testo, apri, aiuto });

        this.parti = creaPannello(documento, { titolo, ruolo: 'dialog', classe: 'cal-pannello' });
        this.parti.pannello.setAttribute('aria-label', titolo);
        const cal = documento.createElement('div');
        cal.className = 'cal';
        this.parti.pannello.append(cal);
        this.cal = cal;
        apri.setAttribute('aria-controls', this.parti.pannello.id);

        this.collega();
        this.aggiornaTesto();
        this.aggiornaAttributi();
    }

    collega() {
        const { originale, testo, apri, parti } = this;
        apri.addEventListener('click', () => (this.aperto() ? this.chiudi({ riporta: true }) : this.apriCalendario()));
        testo.addEventListener('input', evento => {
            this.mascheraScrittura(evento);
            this.aggiornaAvviso();
        });
        testo.addEventListener('change', () => this.leggiScritto());
        testo.addEventListener('keydown', evento => {
            if (evento.altKey && evento.key === 'ArrowDown') {
                evento.preventDefault();
                this.apriCalendario();
            }
        });
        this.cal.addEventListener('focusin', evento => this.mostraControlloAttivo(evento.target));
        parti.pannello.addEventListener('focusout', evento => {
            const verso = evento.relatedTarget;
            if (verso && !parti.pannello.contains(verso) && verso !== apri) this.chiudi();
        });
        originale.addEventListener('change', () => this.aggiornaTesto());
        originale.form?.addEventListener('reset', () => setTimeout(() => this.aggiornaTesto()));
        osservaValore(originale, () => this.aggiornaTesto());
        const Osservatore = this.documento.defaultView?.MutationObserver;
        if (Osservatore) {
            new Osservatore(() => this.aggiornaAttributi()).observe(originale, {
                attributes: true, attributeFilter: ['disabled', 'readonly', 'required', 'aria-invalid', 'aria-describedby', 'hidden', 'min', 'max']
            });
        }
    }

    aperto() {
        return this.apri.getAttribute('aria-expanded') === 'true';
    }

    /** Scrivendo solo cifre, le barre (e lo spazio e i due punti dell'ora) si aggiungono da sole. */
    mascheraScrittura(evento) {
        const { testo, conOra } = this;
        testo.removeAttribute('aria-invalid');
        if (!evento.inputType?.startsWith('insert') || !/^\d$/.test(evento.data ?? '')) return;
        const prima = testo.value.slice(0, -1);
        const fine = testo.selectionStart === testo.value.length;
        if (!fine || prima !== maschera(prima.replace(/\D/g, ''), conOra)) return;
        testo.value = maschera(testo.value.replace(/\D/g, ''), conOra);
    }

    /** Il testo scritto, lasciando il campo: se è una data valida passa al campo originale, altrimenti lo svuota. */
    leggiScritto() {
        const { testo, originale, conOra } = this;
        const iso = isoDaTesto(testo.value, conOra);
        if (iso === null) {
            originale.setCustomValidity(conOra ? 'Scrivi data e ora come gg/mm/aaaa hh:mm.' : 'Scrivi la data come gg/mm/aaaa.');
            testo.setAttribute('aria-invalid', 'true');
            scriviValore(originale, '');
            return;
        }
        originale.setCustomValidity('');
        scriviValore(originale, iso);
        this.aggiornaTesto();
    }

    aggiornaTesto() {
        const { testo, originale, conOra } = this;
        const atteso = testoDaIso(originale.value, conOra);
        // Un testo non valido resta com'è, così chi scrive lo può correggere; un valore arrivato dal codice lo sostituisce.
        if (originale.value || testo.getAttribute('aria-invalid') !== 'true') {
            testo.value = atteso;
            this.aggiornaAvviso();
            if (originale.value) {
                originale.setCustomValidity('');
                this.aggiornaAttributi();
            }
        }
    }

    /** Collega gli orari facoltativi al solo campo interessato, senza riscrivere il valore digitato. */
    impostaOrari(orari) {
        this.orari = orari;
        if (orari && !this.nota) {
            this.nota = this.documento.createElement('span');
            this.nota.id = nuovoId('data-orari');
            this.nota.className = 'data-orari';
            this.nota.setAttribute('role', 'status');
            this.contenitore.after(this.nota);
        }
        this.aggiornaAvviso();
        this.aggiornaAttributi();
    }

    aggiornaAvviso() {
        if (!this.nota) return;
        const iso = isoDaTesto(this.testo.value, true);
        const { min, max } = this.originale;
        const fuoriLimiti = !iso || (min && iso < min) || (max && iso > max);
        const avviso = fuoriLimiti ? '' : this.orari?.avviso(iso);
        this.nota.textContent = this.orari?.stato || avviso || '';
        this.nota.hidden = !this.nota.textContent;
    }

    aggiornaAttributi() {
        const { originale, testo, apri, contenitore } = this;
        testo.disabled = originale.disabled;
        testo.readOnly = originale.readOnly;
        apri.disabled = originale.disabled || originale.readOnly;
        contenitore.hidden = originale.hidden;
        if (originale.required) testo.setAttribute('aria-required', 'true');
        else testo.removeAttribute('aria-required');
        const invalido = originale.getAttribute('aria-invalid');
        if (invalido) testo.setAttribute('aria-invalid', invalido);
        else if (originale.validationMessage === '' || originale.value) testo.removeAttribute('aria-invalid');
        const descrizioni = [originale.getAttribute('aria-describedby'), this.aiuto.id, this.nota?.id].filter(Boolean).join(' ');
        testo.setAttribute('aria-describedby', descrizioni);
        if (apri.disabled && this.aperto()) this.chiudi();
        else if (this.aperto()) this.ridisegnaConFocus();
    }

    /**
     * Una risposta tardiva può cambiare le ore disponibili mentre si naviga con le frecce.
     * Ritrova il pulsante per valore, indipendentemente dalla posizione e dall'ora scelta nella bozza.
     */
    ridisegnaConFocus() {
        const attivo = this.documento.activeElement;
        const dati = this.cal.contains(attivo) ? attivo.dataset : null;
        // L'ora raggiunta con le frecce può finire fra gli altri orari anche se la bozza resta in fascia.
        if (dati?.ora && this.scelto && this.conFasce() && this.oraAmmessa(dati.ora)
                && !this.orari.inFascia(isoGiorno(this.scelto), dati.ora)) {
            this.altriAperti = true;
        }
        this.disegna();
        if (!dati) return;

        const chiave = ['ora', 'giorno', 'anno', 'comando'].find(nome => dati[nome]);
        if (!chiave) return;
        const voci = [...this.cal.querySelectorAll(`[data-${chiave}]`)];
        const corrente = voci.find(voce => voce.dataset[chiave] === dati[chiave] && !voce.disabled);
        if (!corrente) {
            this.metti();
            return;
        }
        if (chiave !== 'comando') {
            for (const voce of voci) voce.tabIndex = voce === corrente ? 0 : -1;
        }
        corrente.focus();
    }

    /**
     * Il browser considera visibile anche la parte del calendario coperta dai comandi fissi.
     * Scorre quanto basta per mostrare il contorno di focus. Con mouse o tocco, spostare il pulsante
     * fra pressione e rilascio farebbe perdere il clic.
     */
    mostraControlloAttivo(controllo) {
        if (!this.conFasce() || !controllo.matches(':focus-visible')) return;
        const piede = this.cal.querySelector('.cal-piede');
        if (piede.contains(controllo)) return;
        const riquadro = controllo.getBoundingClientRect();
        const sopra = this.cal.getBoundingClientRect().top + MARGINE_FOCUS;
        const sotto = piede.getBoundingClientRect().top - MARGINE_FOCUS;
        if (riquadro.bottom > sotto) this.cal.scrollTop += Math.ceil(riquadro.bottom - sotto);
        else if (riquadro.top < sopra) this.cal.scrollTop -= Math.ceil(sopra - riquadro.top);
    }

    /** {@return il primo e l'ultimo giorno che il campo accetta} */
    limiti() {
        const { originale } = this;
        const oggi = this.oggi();
        const inizio = this.orari ? oggi : { anno: oggi.anno - ANNI_PRIMA, mese: 1, giorno: 1 };
        const minimo = leggiGiorno(originale.min) ?? inizio;
        const massimo = leggiGiorno(originale.max) ?? { anno: oggi.anno + ANNI_DOPO, mese: 12, giorno: 31 };
        return {
            minimo: confronta(isoGiorno(minimo), isoGiorno(inizio)) < 0 ? inizio : minimo,
            massimo: confronta(isoGiorno(massimo), isoGiorno({ anno: oggi.anno + ANNI_DOPO, mese: 12, giorno: 31 })) > 0
                ? { anno: oggi.anno + ANNI_DOPO, mese: 12, giorno: 31 } : massimo
        };
    }

    /** {@return se il giorno sta fra min e max del campo} */
    ammesso(giorno) {
        const { minimo, massimo } = this.limiti();
        const iso = isoGiorno(giorno);
        return confronta(iso, isoGiorno(minimo)) >= 0 && confronta(iso, isoGiorno(massimo)) <= 0;
    }

    /** {@return se l'orario, nel giorno scelto, sta fra min e max del campo} */
    oraAmmessa(ora, giorno = this.scelto) {
        if (!giorno) return true;
        const valore = `${isoGiorno(giorno)}T${ora}`;
        const { min, max } = this.originale;
        const minimo = ISO_DATA_ORA.test(min) ? min.slice(0, 16) : '';
        const massimo = ISO_DATA_ORA.test(max) ? max.slice(0, 16) : '';
        return (!minimo || valore >= minimo) && (!massimo || valore <= massimo)
            && (!this.orari || this.orari.valido(valore));
    }

    limita(giorno) {
        const { minimo, massimo } = this.limiti();
        if (confronta(isoGiorno(giorno), isoGiorno(minimo)) < 0) return minimo;
        if (confronta(isoGiorno(giorno), isoGiorno(massimo)) > 0) return massimo;
        return giorno;
    }

    apriCalendario() {
        if (this.apri.disabled || this.aperto()) return;
        const valore = this.originale.value;
        this.scelto = leggiGiorno(valore);
        this.oraScelta = this.conOra ? (ISO_DATA_ORA.exec(valore)?.slice(4, 6).join(':') ?? null) : null;
        this.focale = this.limita(this.scelto ?? this.oggi());
        this.mostrato = { anno: this.focale.anno, mese: this.focale.mese };
        this.vista = 'giorni';
        this.apri.setAttribute('aria-expanded', 'true');
        this.disegna();
        this.riposiziona = apriPannello(this.parti, this.contenitore, ({ riporta = false } = {}) => this.chiudi({ riporta }),
            { stessaLarghezza: false });
        this.metti();
    }

    chiudi({ riporta = false } = {}) {
        if (!this.aperto()) return;
        this.apri.setAttribute('aria-expanded', 'false');
        const dentro = this.parti.pannello.contains(this.documento.activeElement);
        chiudiPannello(this.parti);
        this.riposiziona = null;
        if (riporta || dentro) this.apri.focus();
    }

    /** Porta il fuoco sul giorno (o sull'anno) attivo. */
    metti() {
        const attivo = this.cal.querySelector('.cal-giorno[tabindex="0"], .cal-anno-voce[tabindex="0"]');
        attivo?.focus();
        if (attivo?.classList.contains('cal-anno-voce')) attivo.scrollIntoView?.({ block: 'center' });
        this.cal.querySelector('.cal-ora[tabindex="0"]')?.scrollIntoView?.({ block: 'nearest', inline: 'center' });
    }

    /** {@return se il calendario mostra le fasce dell'erogatore accanto al mese, in due colonne} */
    conFasce() {
        return Boolean(this.conOra && this.vista === 'giorni' && this.orari && !this.orari.stato);
    }

    disegna() {
        const { cal, documento } = this;
        const scorrimento = this.orari ? undefined : cal.querySelector('.cal-ore-scelte')?.scrollLeft;
        const parti = [this.disegnaTesta(), this.vista === 'anni' ? this.disegnaAnni() : this.disegnaGiorni()];
        const dueColonne = this.conFasce();
        cal.classList.toggle('cal-con-fasce', dueColonne);
        if (dueColonne) {
            const legenda = documento.createElement('span');
            legenda.className = 'cal-legenda';
            legenda.textContent = this.orari.legenda;
            const mese = documento.createElement('div');
            mese.className = 'cal-colonna-mese';
            mese.append(...parti, legenda);
            const giorno = documento.createElement('div');
            giorno.className = 'cal-colonna-giorno';
            giorno.append(...this.disegnaGiornoScelto(), this.disegnaOre());
            cal.replaceChildren(mese, giorno, this.disegnaPiede());
        } else {
            if (this.conOra && this.vista === 'giorni') parti.push(this.disegnaOre());
            parti.push(this.disegnaPiede());
            cal.replaceChildren(...parti.filter(Boolean));
        }
        this.mostraOrari(scorrimento);
        this.riposiziona?.();
    }

    /** Titolo e fasce del giorno scelto, sopra i suoi orari. */
    disegnaGiornoScelto() {
        const { documento } = this;
        const titolo = documento.createElement('p');
        titolo.className = 'cal-giorno-titolo';
        const riceve = documento.createElement('p');
        riceve.className = 'cal-giorno-riceve';
        if (!this.scelto) {
            titolo.textContent = 'Scegli un giorno';
            return [titolo];
        }
        const { anno, mese, giorno } = this.scelto;
        const nome = GIORNI[(new Date(Date.UTC(anno, mese - 1, giorno)).getUTCDay() + 6) % 7];
        titolo.textContent = `${nome[0].toUpperCase()}${nome.slice(1)} ${giorno} ${MESI[mese - 1]}`;
        riceve.textContent = this.orari.riceve(isoGiorno(this.scelto));
        return [titolo, riceve];
    }

    /**
     * Mantiene lo scorrimento del campo ordinario. Per gli appuntamenti centra l'ora scelta oppure
     * l'inizio della prima fascia utile anche quando cambia il giorno.
     */
    mostraOrari(scorrimento) {
        const riga = this.cal.querySelector('.cal-ore-scelte');
        if (!riga) return;
        if (Number.isFinite(scorrimento)) {
            riga.scrollLeft = scorrimento;
            return;
        }
        const voce = riga.querySelector('.cal-ora[tabindex="0"]');
        const distanza = (voce?.offsetLeft ?? Number.NaN) - (riga.offsetLeft ?? 0);
        if (Number.isFinite(distanza)) riga.scrollLeft = Math.max(0, distanza - (riga.clientWidth - voce.offsetWidth) / 2);
    }

    disegnaTesta() {
        const { documento, mostrato } = this;
        const testa = documento.createElement('div');
        testa.className = 'cal-testa';
        const freccia = (etichetta, mesi) => {
            const pulsante = documento.createElement('button');
            pulsante.type = 'button';
            pulsante.dataset.comando = mesi < 0 ? 'precedente' : 'successivo';
            pulsante.setAttribute('aria-label', etichetta);
            pulsante.append(icona('arrow', 'icon', documento));
            const vicino = spostaMesi({ ...mostrato, giorno: 1 }, mesi);
            const { minimo, massimo } = this.limiti();
            const fuori = mesi < 0
                ? vicino.anno * 12 + vicino.mese < minimo.anno * 12 + minimo.mese
                : vicino.anno * 12 + vicino.mese > massimo.anno * 12 + massimo.mese;
            pulsante.disabled = fuori;
            pulsante.addEventListener('click', () => this.cambiaMese(mesi));
            return pulsante;
        };
        const mese = documento.createElement('button');
        mese.type = 'button';
        mese.className = 'cal-mese';
        mese.dataset.comando = 'mese';
        mese.setAttribute('aria-expanded', String(this.vista === 'anni'));
        const scritta = documento.createElement('span');
        scritta.setAttribute('aria-live', 'polite');
        scritta.textContent = this.vista === 'anni' ? 'Scegli l’anno' : `${MESI[mostrato.mese - 1]} ${mostrato.anno}`;
        mese.append(scritta, icona('chevron', 'icon', documento));
        mese.addEventListener('click', () => {
            this.vista = this.vista === 'anni' ? 'giorni' : 'anni';
            this.disegna();
            this.metti();
        });
        if (this.vista === 'anni') {
            const vuoto = () => documento.createElement('span');
            testa.append(vuoto(), mese, vuoto());
        } else {
            testa.append(freccia('Mese precedente', -1), mese, freccia('Mese successivo', 1));
        }
        return testa;
    }

    disegnaGiorni() {
        const { documento, mostrato } = this;
        const oggi = isoGiorno(this.oggi());
        const scelto = this.scelto ? isoGiorno(this.scelto) : '';
        const focale = isoGiorno(this.focale);
        const tabella = documento.createElement('table');
        tabella.className = 'cal-griglia';
        tabella.setAttribute('aria-label', `${MESI[mostrato.mese - 1]} ${mostrato.anno}`);
        const intestazione = documento.createElement('thead');
        const riga = documento.createElement('tr');
        for (const nome of GIORNI) {
            const cella = documento.createElement('th');
            cella.scope = 'col';
            const sigla = documento.createElement('abbr');
            sigla.title = nome;
            sigla.textContent = nome[0].toUpperCase();
            cella.append(sigla);
            riga.append(cella);
        }
        intestazione.append(riga);
        const corpo = documento.createElement('tbody');
        for (const settimana of settimaneDelMese(mostrato.anno, mostrato.mese)) {
            const fila = documento.createElement('tr');
            settimana.forEach((giorno, posto) => {
                const cella = documento.createElement('td');
                const pulsante = documento.createElement('button');
                pulsante.type = 'button';
                pulsante.className = 'cal-giorno';
                const iso = isoGiorno(giorno);
                pulsante.dataset.giorno = iso;
                pulsante.textContent = String(giorno.giorno);
                pulsante.setAttribute('aria-label', `${GIORNI[posto]} ${giorno.giorno} ${MESI[giorno.mese - 1]} ${giorno.anno}`);
                pulsante.setAttribute('aria-pressed', String(iso === scelto));
                pulsante.tabIndex = iso === focale ? 0 : -1;
                if (giorno.mese !== mostrato.mese) pulsante.classList.add('fuori');
                if (iso === oggi) {
                    pulsante.classList.add('oggi');
                    pulsante.setAttribute('aria-current', 'date');
                }
                pulsante.disabled = !this.ammesso(giorno);
                if (!pulsante.disabled && this.orari?.primaUtile(iso, this.originale.min, this.originale.max)) {
                    pulsante.classList.add('in-fascia');
                    pulsante.setAttribute('aria-label', pulsante.getAttribute('aria-label') + ', ' + this.orari.etichettaGiorno);
                }
                pulsante.addEventListener('click', () => this.scegliGiorno(giorno));
                pulsante.addEventListener('keydown', evento => this.tastoGiorno(evento));
                cella.append(pulsante);
                fila.append(cella);
            });
            corpo.append(fila);
        }
        tabella.append(intestazione, corpo);
        return tabella;
    }

    disegnaAnni() {
        const { documento, mostrato } = this;
        const { minimo, massimo } = this.limiti();
        const anni = documento.createElement('div');
        anni.className = 'cal-anni';
        anni.setAttribute('role', 'group');
        anni.setAttribute('aria-label', 'Anni');
        for (let anno = massimo.anno; anno >= minimo.anno; anno--) {
            const voce = documento.createElement('button');
            voce.type = 'button';
            voce.className = 'cal-anno-voce';
            voce.textContent = String(anno);
            voce.dataset.anno = String(anno);
            voce.setAttribute('aria-pressed', String(anno === mostrato.anno));
            voce.tabIndex = anno === mostrato.anno ? 0 : -1;
            voce.addEventListener('click', () => this.scegliAnno(anno));
            voce.addEventListener('keydown', evento => this.tastoAnno(evento, anno));
            anni.append(voce);
        }
        return anni;
    }

    disegnaOre() {
        const { documento } = this;
        const ore = documento.createElement('div');
        ore.className = 'cal-ore';
        const nome = documento.createElement('span');
        nome.id = nuovoId('cal-ore');
        nome.textContent = 'Ora';
        const scelte = documento.createElement('div');
        scelte.className = 'cal-ore-scelte';
        scelte.setAttribute('role', 'group');
        scelte.setAttribute('aria-labelledby', nome.id);
        // Col mouse la rotella scorre la riga in orizzontale: senza, gli orari dopo le 9 si raggiungono solo trascinando
        // la barra di scorrimento.
        if (!this.conFasce()) scelte.addEventListener('wheel', evento => scorriConRotella(scelte, evento), { passive: false });
        const data = this.scelto ? isoGiorno(this.scelto) : null;
        const prima = data && this.orari?.primaUtile(data, this.originale.min, this.originale.max);
        const griglia = orariProposti(this.oraScelta);
        const orari = this.orari?.suggerimenti(data, griglia, prima) ?? griglia;
        const abilitati = new Set(orari.filter(ora => this.oraAmmessa(ora)));
        const attivo = abilitati.has(this.oraScelta) ? this.oraScelta : prima ?? abilitati.values().next().value;
        const gruppi = this.conFasce() ? this.gruppiOre(ore, nome, scelte, data, orari) : null;
        for (const ora of orari) {
            const voce = documento.createElement('button');
            voce.type = 'button';
            voce.className = 'cal-ora';
            voce.textContent = ora;
            voce.dataset.ora = ora;
            voce.setAttribute('aria-pressed', String(ora === this.oraScelta));
            voce.disabled = !abilitati.has(ora);
            if (!voce.disabled && this.orari?.inFascia(data, ora)) {
                voce.classList.add('in-fascia');
                voce.setAttribute('aria-label', ora + ', ' + this.orari.etichettaOra);
            }
            voce.tabIndex = ora === attivo ? 0 : -1;
            voce.addEventListener('click', () => {
                this.oraScelta = ora;
                this.disegna();
                this.cal.querySelector(`.cal-ora[data-ora="${ora}"]`)?.focus();
            });
            voce.addEventListener('keydown', evento => this.tastoOra(evento));
            (gruppi ? (voce.classList.contains('in-fascia') ? gruppi.dentro : gruppi.fuori) : scelte).append(voce);
        }
        if (gruppi) {
            gruppi.completa();
        } else {
            const descrizione = this.orari?.descrizione(data);
            if (descrizione) nome.textContent += ' · ' + descrizione;
            ore.append(nome, scelte);
        }
        this.aggiungiAvviso(ore, data);
        return ore;
    }

    /**
     * Con le fasce dell'erogatore gli orari si dividono in due griglie: prima quelli nelle fasce, poi gli altri, che
     * restano chiusi finché servono. Si aprono da soli se il giorno non ha fasce o l'ora scelta ne è fuori.
     */
    gruppiOre(ore, nome, dentro, data, orari) {
        const { documento } = this;
        ore.classList.add('cal-ore-fasce');
        nome.textContent = this.orari.gruppoInFascia;
        dentro.classList.add('cal-ore-griglia');
        const fuori = documento.createElement('div');
        fuori.className = 'cal-ore-scelte cal-ore-griglia';
        fuori.setAttribute('role', 'group');
        const apri = documento.createElement('button');
        apri.type = 'button';
        apri.className = 'cal-altri-orari';
        apri.dataset.comando = 'altri-orari';
        apri.id = nuovoId('cal-altri');
        const testo = documento.createElement('span');
        testo.textContent = this.orari.altriOrari;
        apri.append(icona('chevron', 'icon', documento), testo);
        fuori.setAttribute('aria-labelledby', apri.id);
        apri.setAttribute('aria-controls', fuori.id = nuovoId('cal-ore-altre'));
        const sceltaFuori = Boolean(data && this.oraScelta && !this.orari.inFascia(data, this.oraScelta));
        // Chiudendo «Altri orari» l'unica ora raggiungibile con Tab può finire nascosta: passa alla prima visibile.
        const tabSuOraVisibile = () => {
            const visibili = [...dentro.children, ...(fuori.hidden ? [] : fuori.children)].filter(voce => !voce.disabled);
            if (!visibili.length || visibili.some(voce => voce.tabIndex === 0)) return;
            for (const voce of fuori.children) voce.tabIndex = -1;
            visibili[0].tabIndex = 0;
        };
        const imposta = aperto => {
            fuori.hidden = !aperto;
            apri.setAttribute('aria-expanded', String(aperto));
            tabSuOraVisibile();
        };
        imposta(Boolean(this.altriAperti || sceltaFuori));
        apri.addEventListener('click', () => {
            this.altriAperti = fuori.hidden;
            imposta(this.altriAperti);
        });
        ore.append(nome, dentro, apri, fuori);
        return {
            dentro, fuori,
            /** Dopo l'inserimento delle ore: senza ore in fascia resta la sola griglia degli altri orari. */
            completa() {
                if (dentro.children.length) {
                    tabSuOraVisibile();
                    return;
                }
                nome.hidden = true;
                dentro.hidden = true;
                apri.hidden = true;
                imposta(true);
                fuori.setAttribute('aria-labelledby', nome.id);
                nome.textContent = 'Ora';
                nome.hidden = false;
                ore.replaceChildren(nome, fuori);
            }
        };
    }

    aggiungiAvviso(ore, data) {
        if (!data || !this.oraScelta || !this.orari || !this.oraAmmessa(this.oraScelta)) return;
        const avviso = this.orari.avviso(data + 'T' + this.oraScelta);
        if (!avviso) return;
        const nota = this.documento.createElement('span');
        nota.className = 'cal-avviso';
        nota.setAttribute('role', 'status');
        nota.textContent = avviso;
        ore.append(nota);
    }

    disegnaPiede() {
        const { documento } = this;
        const piede = documento.createElement('div');
        piede.className = 'cal-piede';
        const pulsante = (testo, classe, azione) => {
            const elemento = documento.createElement('button');
            elemento.type = 'button';
            elemento.dataset.comando = testo;
            elemento.className = `btn ${classe} btn-sm`;
            elemento.textContent = testo;
            elemento.addEventListener('click', azione);
            return elemento;
        };
        if (this.conOra) {
            const conferma = pulsante('Conferma', 'btn-primary', () => this.conferma());
            conferma.disabled = !this.scelto || !this.oraScelta || !this.ammesso(this.scelto) || !this.oraAmmessa(this.oraScelta);
            piede.append(pulsante('Annulla', 'btn-ghost', () => this.chiudi({ riporta: true })), conferma);
            return piede;
        }
        const oggi = pulsante('Oggi', 'btn-ghost', () => this.scegliGiorno(this.oggi()));
        oggi.disabled = !this.ammesso(this.oggi());
        const cancella = pulsante('Cancella', 'btn-ghost', () => this.scrivi(''));
        cancella.disabled = !this.originale.value;
        piede.append(oggi, cancella);
        return piede;
    }

    cambiaMese(mesi) {
        this.focale = this.limita(spostaMesi(this.focale, mesi));
        this.mostrato = { anno: this.focale.anno, mese: this.focale.mese };
        this.disegna();
    }

    scegliAnno(anno) {
        this.focale = this.limita(spostaMesi({ ...this.focale, anno }, 0));
        this.mostrato = { anno: this.focale.anno, mese: this.focale.mese };
        this.vista = 'giorni';
        this.disegna();
        this.metti();
    }

    scegliGiorno(giorno) {
        if (!this.ammesso(giorno)) return;
        if (!this.conOra) {
            this.scrivi(isoGiorno(giorno));
            return;
        }
        this.scelto = giorno;
        this.focale = giorno;
        this.mostrato = { anno: giorno.anno, mese: giorno.mese };
        if (this.oraScelta && !this.oraAmmessa(this.oraScelta)) this.oraScelta = null;
        this.disegna();
        this.metti();
    }

    conferma() {
        if (!this.scelto || !this.oraScelta || !this.ammesso(this.scelto) || !this.oraAmmessa(this.oraScelta)) return;
        this.scrivi(`${isoGiorno(this.scelto)}T${this.oraScelta}`);
    }

    scrivi(valore) {
        this.originale.setCustomValidity('');
        this.testo.removeAttribute('aria-invalid');
        this.chiudi({ riporta: true });
        if (!scriviValore(this.originale, valore)) this.aggiornaTesto();
    }

    tastoGiorno(evento) {
        const passi = { ArrowLeft: -1, ArrowRight: 1, ArrowUp: -7, ArrowDown: 7 };
        const posto = giornoDellaSettimana(this.focale);
        let nuovo = null;
        if (passi[evento.key]) nuovo = spostaGiorni(this.focale, passi[evento.key]);
        else if (evento.key === 'Home') nuovo = spostaGiorni(this.focale, -posto);
        else if (evento.key === 'End') nuovo = spostaGiorni(this.focale, 6 - posto);
        else if (evento.key === 'PageUp') nuovo = spostaMesi(this.focale, evento.shiftKey ? -12 : -1);
        else if (evento.key === 'PageDown') nuovo = spostaMesi(this.focale, evento.shiftKey ? 12 : 1);
        if (!nuovo) return;
        evento.preventDefault();
        this.focale = this.limita(nuovo);
        this.mostrato = { anno: this.focale.anno, mese: this.focale.mese };
        this.disegna();
        this.metti();
    }

    tastoAnno(evento, anno) {
        const passi = { ArrowLeft: 1, ArrowRight: -1, ArrowUp: 4, ArrowDown: -4 };
        if (!passi[evento.key]) return;
        evento.preventDefault();
        const { minimo, massimo } = this.limiti();
        const nuovo = Math.min(massimo.anno, Math.max(minimo.anno, anno + passi[evento.key]));
        for (const voce of this.cal.querySelectorAll('.cal-anno-voce')) voce.tabIndex = voce.dataset.anno === String(nuovo) ? 0 : -1;
        const voce = this.cal.querySelector(`.cal-anno-voce[data-anno="${nuovo}"]`);
        voce?.focus();
        voce?.scrollIntoView?.({ block: 'nearest' });
    }

    tastoOra(evento) {
        const passo = { ArrowLeft: -1, ArrowRight: 1, Home: -Infinity, End: Infinity }[evento.key];
        if (!passo) return;
        evento.preventDefault();
        // In ordine di orario anche quando le fasce dividono le ore in due griglie; si salta la griglia chiusa.
        const voci = [...this.cal.querySelectorAll('.cal-ora')]
            .filter(voce => !voce.disabled && !voce.parentElement?.hidden)
            .sort((a, b) => confronta(a.dataset.ora, b.dataset.ora));
        const attuale = voci.indexOf(evento.target);
        const indice = Number.isFinite(passo) ? Math.min(voci.length - 1, Math.max(0, attuale + passo)) : passo < 0 ? 0 : voci.length - 1;
        for (const voce of voci) voce.tabIndex = -1;
        voci[indice].tabIndex = 0;
        voci[indice].focus();
        voci[indice].scrollIntoView?.({ block: 'nearest', inline: 'nearest' });
    }
}

const collegati = new WeakMap();

/** Aggiorna i suggerimenti del calendario anche quando i controlli di pagina sono già stati inizializzati. */
export function impostaOrariCampo(campo, orari) {
    if (campo?.type !== 'datetime-local') return;
    const calendario = collegati.get(campo) ?? (orari && collegaCampoData(campo));
    calendario?.impostaOrari(orari);
}

/** Arricchisce un campo data o data e ora; uno già arricchito, o con data-nativo, resta com'è. */
export function collegaCampoData(campo, opzioni = {}) {
    if (collegati.has(campo) || campo.matches('[data-nativo]') || !['date', 'datetime-local'].includes(campo.type)) return null;
    const calendario = new CampoData(campo, opzioni);
    collegati.set(campo, calendario);
    return calendario;
}

/** Arricchisce ogni campo data dentro la radice, la radice compresa. */
export function collegaCampiData(radice) {
    const selettore = 'input[type="date"], input[type="datetime-local"]';
    if (radice.matches?.(selettore)) collegaCampoData(radice);
    for (const campo of radice.querySelectorAll?.(selettore) ?? []) collegaCampoData(campo);
}
