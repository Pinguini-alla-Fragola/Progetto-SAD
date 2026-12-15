import { intervalliDelGiorno } from './orari-offerta.js';
import { daIsoAOraDiRoma, istanteDaOraDiRoma } from './fuso-roma.js';

const FUORI_FASCIA = 'Orario fuori dalle fasce dell’OPT. Verifica l’accordo con l’erogatore';
const dueCifre = n => String(n).padStart(2, '0');
const oraDaMinuti = minuti => dueCifre(Math.floor(minuti / 60)) + ':' + dueCifre(minuti % 60);
const contiene = (fascia, ora) => fascia.inizio <= ora && ora < fascia.fine;

/**
 * Orari abituali di una singola misura. I limiti riguardano il solo istante di inizio.
 * L'assenza di dichiarazioni e una lettura fallita lasciano disponibile il campo ordinario.
 */
export class OrariAppuntamento {
    constructor(fasce, adesso = () => new Date()) {
        this.legenda = 'Giorni in cui l’OPT riceve';
        this.etichettaGiorno = 'orari dell’OPT disponibili';
        this.etichettaOra = 'in fascia dell’OPT';
        this.gruppoInFascia = 'Negli orari dell’OPT';
        this.altriOrari = 'Altri orari';
        this.settimana = Array.from({ length: 7 }, (_, i) => intervalliDelGiorno(fasce ?? [], i + 1));
        this.adesso = adesso;
        this.stato = fasce == null ? 'Orari non disponibili' : '';
        if (fasce?.length === 0) this.stato = 'Orari da completare';
    }

    /** Il giorno ISO si ricava dalla data civile, indipendentemente dal fuso del dispositivo. */
    delGiorno(data) {
        if (!data) return [];
        const giorno = new Date(data + 'T00:00Z').getUTCDay() || 7;
        return this.settimana[giorno - 1] ?? [];
    }

    /** Verifica l'esistenza dell'istante anche al cambio d'ora e applica il limite temporale del server. */
    valido(valore) {
        const istante = istanteDaOraDiRoma(valore);
        return istante !== null && istante >= this.adesso();
    }

    /** Prima apertura utile, anche se il minimo cade dentro una fascia o nel salto dell'ora legale. */
    primaUtile(data, min, max) {
        const fasce = this.delGiorno(data);
        if (!fasce.length) return null;
        const ora = this.adesso().getTime();
        const prossimoMinuto = new Date(Math.ceil(ora / 60000) * 60000);
        const adesso = daIsoAOraDiRoma(prossimoMinuto);
        const minimo = min > adesso ? min : adesso;
        if (data < minimo.slice(0, 10)) return null;
        const limite = minimo.startsWith(data) ? minimo.slice(11, 16) : '00:00';
        for (const fascia of fasce) {
            const inizio = fascia.inizio < limite ? limite : fascia.inizio;
            const utile = this.primoMinutoValido(data, inizio, fascia.fine, max);
            if (utile) return utile;
        }
        return null;
    }

    /** Salta i minuti civili inesistenti senza spostare la fine della fascia. */
    primoMinutoValido(data, inizio, fine, max) {
        const [ore, minuti] = inizio.split(':').map(Number);
        for (let m = ore * 60 + minuti; m < 1440; m++) {
            const ora = oraDaMinuti(m);
            const istante = data + 'T' + ora;
            if (ora >= fine || (max && istante > max)) break;
            if (this.valido(istante)) return ora;
        }
        return null;
    }

    /** Unisce alla griglia le aperture precise e le mezz'ore utili fuori dalla griglia. */
    suggerimenti(data, griglia, prima) {
        const valori = new Set(griglia);
        if (prima) valori.add(prima);
        for (const fascia of this.delGiorno(data)) {
            valori.add(fascia.inizio);
            for (let m = 0; m < 1440; m += 30) {
                const ora = oraDaMinuti(m);
                if (contiene(fascia, ora)) valori.add(ora);
            }
        }
        return [...valori].sort((a, b) => a.localeCompare(b));
    }

    inFascia(data, ora) {
        return this.delGiorno(data).some(f => contiene(f, ora));
    }

    descrizione(data) {
        if (this.stato || !data) return this.stato;
        const intervalli = this.delGiorno(data).map(f => f.inizio + '–' + f.fine);
        return intervalli.length ? intervalli.join(', ') : 'Nessuna fascia per questo giorno';
    }

    /** Frase sopra gli orari del giorno scelto, con le stesse fasce di {@link descrizione}. */
    riceve(data) {
        if (this.stato || !data) return this.stato;
        return this.delGiorno(data).length ? 'L’OPT riceve ' + this.descrizione(data)
            : 'Nessuna fascia per questo giorno: puoi proporre lo stesso un orario.';
    }

    /** Stesso messaggio per la bozza nel calendario e il valore scritto a mano. */
    avviso(valore) {
        if (this.stato || !valore || !this.valido(valore)) return '';
        const [data, ora] = valore.split('T');
        return this.inFascia(data, ora) ? '' : FUORI_FASCIA;
    }
}
