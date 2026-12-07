import { api } from './area-client.js';
import { opzione } from './conteggi-scelta-misura.js';
import { RiquadroRettifica } from './rettifiche-disponibilita.js';

const TESTI = {
    oggetto: 'i conteggi di questo trimestre',
    chiusa: 'Il Banco non ha aperto le correzioni dei conteggi: quelli inviati restano come sono.'
};
const PIU_TRIMESTRI = 'Per correggere un invio consulta un solo trimestre: lascia vuoto il periodo finale.';

/**
 * Conteggi consultati raggruppati per misura, nell'ordine in cui arrivano.
 *
 * @param {Array<{conteggio: {misuraId: number, voce: string, valore: number|string}}>} dati righe della consultazione
 * @returns {Map<string, Array<{voce: string, valore: string}>>} voci e valori inviati per misura
 */
export function vociPerMisura(dati) {
    const misure = new Map();
    for (const { conteggio } of dati || []) {
        const chiave = String(conteggio.misuraId);
        if (!misure.has(chiave)) misure.set(chiave, []);
        misure.get(chiave).push({ voce: conteggio.voce, valore: String(conteggio.valore ?? '') });
    }
    return misure;
}

/**
 * «Correggi invio» sotto gli invii registrati della OPT (#420). Con un solo trimestre consultato chiede al server se il
 * Banco ammette la correzione e apre il modulo precompilato con la misura scelta. Una vista su più trimestri non si
 * corregge: il riquadro chiede di sceglierne uno. Il controllo vero resta nel salvataggio dei conteggi.
 */
export class BarraCorrezioneConteggi {
    /**
     * @param {(id: string) => string} nomeMisura nome della misura nel catalogo
     * @param {(correzione: object) => unknown} apriModulo apre il modulo per la correzione scelta
     * @returns {BarraCorrezioneConteggi | null} la barra, o null se la pagina non la prevede
     */
    static collega(nomeMisura, apriModulo) {
        const byId = id => document.getElementById(id);
        const [riquadro, testo, pulsante] = ['rettifica-conteggi', 'rettifica-conteggi-stato', 'rettifica-conteggi-apri']
            .map(byId);
        if (!riquadro || !testo || !pulsante) return null;
        return new BarraCorrezioneConteggi({ riquadro, testo, pulsante, scelta: byId('rettifica-conteggi-scelta'),
            menu: byId('rettifica-conteggi-misura') }, nomeMisura, apriModulo);
    }

    constructor({ riquadro, testo, pulsante, scelta, menu }, nomeMisura, apriModulo) {
        this.riquadro = new RiquadroRettifica({ riquadro, testo, pulsante }, TESTI);
        Object.assign(this, { pulsante, scelta, menu, nomeMisura, apriModulo });
        /** @type {{anno: number, trimestre: number, misure: Map<string, Array<object>>} | null} */
        this.consultati = null;
        pulsante.addEventListener('click', () => this.apri());
    }

    nascondi() {
        this.consultati = null;
        this.riquadro.nascondi();
    }

    /**
     * Dopo ogni consultazione: senza righe il riquadro sparisce, con più trimestri chiede di sceglierne uno.
     *
     * @param {{anno: string, trimestre: string, annoFine?: string, trimestreFine?: string}} periodo periodo consultato
     * @param {Array<object>} dati righe mostrate
     */
    aggiorna(periodo, dati) {
        const misure = vociPerMisura(dati);
        if (misure.size === 0) return this.nascondi();
        if (periodo.annoFine || periodo.trimestreFine) {
            this.consultati = null;
            this.riquadro.blocca(PIU_TRIMESTRI);
            this.mostraMisure(new Map());
            return undefined;
        }
        const { anno, trimestre } = periodo;
        this.consultati = { anno: Number(anno), trimestre: Number(trimestre), misure };
        this.mostraMisure(misure);
        const parametri = new URLSearchParams({ anno, trimestre });
        return this.riquadro.verifica(() => api(`/api/monitoraggio/conteggi-opt/rettifica?${parametri}`));
    }

    /** Con più misure nel trimestre la OPT sceglie quale correggere. */
    mostraMisure(misure) {
        if (this.menu) this.menu.replaceChildren(...[...misure.keys()].map(id => opzione(id, this.nomeMisura(id))));
        if (this.scelta) this.scelta.hidden = misure.size < 2;
    }

    apri() {
        const { consultati } = this;
        if (!consultati || this.pulsante.disabled) return undefined;
        const misuraId = consultati.misure.has(this.menu?.value) ? this.menu.value : [...consultati.misure.keys()][0];
        return this.apriModulo({ anno: consultati.anno, trimestre: consultati.trimestre, misuraId,
            nomeMisura: this.nomeMisura(misuraId), voci: consultati.misure.get(misuraId) });
    }
}
