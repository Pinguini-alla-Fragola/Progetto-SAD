import { api } from './area-client.js';
import { leggiElenco, leggiMisurePerId, ricordaElenco } from './catalogo-condiviso.js';
import { registraErrore } from './registro-errori.js';

function etichettaMisura(m, fallbackId) {
    const nome = m.dati?.nome || m.nome || `Misura #${fallbackId ?? m.id}`;
    return m.attiva === false ? `${nome} (disattivata)` : nome;
}

/**
 * Nomi delle misure citate nei conteggi. Il Banco legge tutto il catalogo, anche le misure disattivate; la OPT
 * solo quelle che può dichiarare. Le misure fuori dal catalogo si chiedono per id una sola volta.
 */
export class CatalogoConteggi {
    /** @param {'opt' | 'banco'} area */
    constructor(area) {
        this.url = area === 'banco' ? '/api/catalogo/misure/tutte' : '/api/catalogo/misure';
        this.nomi = new Map();
        this.nonTrovate = new Set();
        /** Una lettura più recente del catalogo rende inutili le risposte di quelle precedenti. */
        this.versione = 0;
        /** @type {((misure: object[]) => void) | null} riceve ogni elenco valido, dopo l'aggiornamento dei nomi */
        this.onAggiornato = null;
    }

    /** Il catalogo è condiviso con gli altri pannelli; dopo un salvataggio rifiutato si rilegge dal server. */
    leggi({ fresco = false } = {}) {
        if (!fresco) return leggiElenco(this.url);
        return api(this.url).then(dati => {
            ricordaElenco(this.url, dati);
            return dati;
        });
    }

    /** @returns {boolean} false se la risposta non è un elenco */
    aggiorna(misure) {
        if (!Array.isArray(misure)) return false;
        const presenti = new Set();
        for (const m of misure) {
            const id = String(m.id);
            presenti.add(id);
            this.nonTrovate.delete(id);
            this.nomi.set(id, etichettaMisura(m, id));
        }
        for (const id of [...this.nomi.keys()]) {
            if (!presenti.has(id)) this.nomi.delete(id);
        }
        this.onAggiornato?.(misure);
        return true;
    }

    nome(id) {
        return this.nomi.get(String(id)) || `Misura #${id}`;
    }

    /** @returns {Promise<string[]>} gli id rimasti senza nome per un errore di lettura */
    async risolviMancanti(dati) {
        const mancanti = [...new Set((dati || [])
            .map(item => String(item?.conteggio?.misuraId ?? ''))
            .filter(id => id && !this.nomi.has(id) && !this.nonTrovate.has(id)))];
        if (mancanti.length === 0) return [];
        try {
            const { trovate, sconosciute } = await leggiMisurePerId(mancanti);
            for (const [id, misura] of trovate) this.nomi.set(id, etichettaMisura(misura, id));
            for (const id of sconosciute) this.nonTrovate.add(id);
            return [];
        } catch (causa) {
            registraErrore('Nomi delle misure non disponibili', causa);
            return mancanti;
        }
    }
}
