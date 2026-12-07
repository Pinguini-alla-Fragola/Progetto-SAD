import { api } from './area-client.js';
import { el } from './dom.js';
import { RiquadroRettifica } from './rettifiche-disponibilita.js';
import { descriviVersione } from './scheda-dettaglio.js';

const TESTI = {
    oggetto: 'questa scheda',
    chiusa: 'Il Banco non ha aperto le rettifiche delle schede: questa scheda resta com’è.'
};
/** Campi del modulo che la rettifica precompila con i dati in vigore. */
const CAMPI = ['nome', 'cognome', 'codiceFiscale', 'luogoNascita', 'dataNascita', 'qualifica', 'tipologiaContratto',
    'areaLivello', 'ore', 'costoOrarioLordo'];

const periodoDi = scheda => `${scheda.sintesi.trimestre.numero}º trimestre ${scheda.sintesi.trimestre.anno}`;

/**
 * Riquadro «Rettifica scheda» in coda al dettaglio di una scheda propria (#416): dice se il Banco ammette ora la
 * rettifica e fino a quando, e apre il modulo precompilato.
 *
 * @param {object} scheda scheda consultata, con i dati e la versione in vigore
 * @param {(scheda: object) => unknown} apri apre il modulo per la rettifica
 * @returns {HTMLElement} il riquadro, che si aggiorna appena arriva la risposta del server
 */
export function riquadroRettificaScheda(scheda, apri) {
    const riquadro = el('div', null, 'stato-rettifiche barra-rettifica');
    const descrizione = el('div', null, 'stato-rettifiche-testo');
    const testo = el('p');
    testo.setAttribute('role', 'status');
    descrizione.append(el('strong', 'Rettifica scheda'), testo);
    const azioni = el('div', null, 'picus-actions');
    const pulsante = el('button', 'Correggi invio', 'btn btn-secondary btn-sm');
    pulsante.type = 'button';
    pulsante.disabled = true;
    pulsante.addEventListener('click', () => (pulsante.disabled ? undefined : apri(scheda)));
    azioni.append(pulsante);
    riquadro.append(descrizione, azioni);
    void new RiquadroRettifica({ riquadro, testo, pulsante }, TESTI).verifica(async () => {
        const finestra = await api('/api/monitoraggio/schede-operatore/rettifica');
        return { finestra, ammessa: finestra?.aperta === true };
    });
    return riquadro;
}

/**
 * Rettifica di una scheda inviata nel modulo di compilazione (#416): periodo bloccato sul trimestre della scheda,
 * campi precompilati con i dati in vigore e invio con PUT. Un rifiuto lascia aperta la rettifica con i valori scritti.
 */
export class CorrezioneScheda {
    /**
     * @param {{form: HTMLFormElement, voci: HTMLElement, caricaModulo: () => Promise<boolean>}} dipendenze modulo
     *     della scheda e caricamento delle categorie del periodo indicato nel modulo
     */
    constructor({ form, voci, caricaModulo }) {
        Object.assign(this, { form, voci, caricaModulo });
        this.avviso = document.getElementById('scheda-correzione');
        this.titolo = document.getElementById('scheda-correzione-titolo');
        this.testo = document.getElementById('scheda-correzione-testo');
        this.submit = form.querySelector?.('button[type="submit"]') ?? null;
        /** @type {object | null} scheda in rettifica */
        this.scheda = null;
    }

    get attiva() {
        return this.scheda !== null;
    }

    /** Indirizzo della rettifica, con la versione da cui parte: il server rifiuta se nel frattempo è cambiata. */
    get indirizzo() {
        const { sintesi, versione } = this.scheda;
        const parametri = new URLSearchParams({ versione: String(versione?.numero ?? 1) });
        return `/api/monitoraggio/schede-operatore/${encodeURIComponent(sintesi.id)}?${parametri}`;
    }

    /** Testo dell'esito dopo una rettifica accettata. */
    esito(ricevuta) {
        return `Rettifica registrata: la scheda del ${periodoDi(this.scheda)} è ora alla versione `
            + `${ricevuta?.versione?.numero ?? '—'}. Il riepilogo del Banco usa i nuovi valori.`;
    }

    /** Blocca anno e trimestre: si rettifica solo il trimestre della scheda. */
    bloccaPeriodo() {
        const { anno, trimestre } = this.form.elements;
        if (anno) anno.disabled = this.attiva;
        if (trimestre) trimestre.disabled = this.attiva;
    }

    /** @param {object} scheda scheda consultata, con i dati e la versione in vigore */
    async apri(scheda) {
        this.scheda = scheda;
        const { anno, trimestre } = this.form.elements;
        anno.value = String(scheda.sintesi.trimestre.anno);
        trimestre.value = String(scheda.sintesi.trimestre.numero);
        this.mostra(true);
        document.getElementById('scheda-tab-compila')?.click?.();
        const caricato = await this.caricaModulo();
        if (this.scheda !== scheda) return;
        if (caricato) this.precompila(scheda.dati || {});
        this.titolo?.focus?.();
    }

    /** Esce dalla rettifica e svuota i campi, così i dati della scheda non diventano un nuovo invio per sbaglio. */
    chiudi() {
        if (!this.attiva) return;
        this.precompila({});
        this.scheda = null;
        this.mostra(false);
    }

    mostra(attiva) {
        this.bloccaPeriodo();
        if (this.avviso) this.avviso.hidden = !attiva;
        if (this.submit) this.submit.textContent = attiva ? 'Invia rettifica' : 'Invia scheda';
        if (!attiva || !this.testo) return;
        const versione = descriviVersione(this.scheda.versione);
        this.testo.textContent = `Stai rettificando la scheda del ${periodoDi(this.scheda)}`
            + (versione ? ` (${versione.toLowerCase()})` : '') + '. Il modulo riporta i dati in vigore: la rettifica '
            + 'li sostituisce tutti e un conteggio lasciato vuoto non è più dichiarato.';
    }

    precompila(dati) {
        for (const nome of CAMPI) {
            const controllo = this.form.elements?.[nome];
            if (controllo) controllo.value = dati[nome] == null ? '' : String(dati[nome]);
        }
        const conteggi = dati.conteggi || {};
        for (const input of this.voci.querySelectorAll('input[data-categoria]')) {
            const valore = conteggi[input.dataset.categoria];
            input.value = valore == null ? '' : String(valore);
        }
    }
}
