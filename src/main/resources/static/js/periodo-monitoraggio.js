import { registraErrore } from './registro-errori.js';

/** Il trimestre concluso più recente secondo il calendario usato dal Banco. */
export function ultimoTrimestreConcluso(oggi = new Date()) {
    let anno = oggi.getFullYear();
    let mese = oggi.getMonth() + 1;
    try {
        const parti = new Intl.DateTimeFormat('it-IT', {
            timeZone: 'Europe/Rome',
            year: 'numeric',
            month: 'numeric'
        }).formatToParts(oggi);
        anno = Number(parti.find(parte => parte.type === 'year').value);
        mese = Number(parti.find(parte => parte.type === 'month').value);
    } catch (causa) {
        // Il calendario di sistema resta utilizzabile senza il supporto ai fusi orari.
        registraErrore('Fuso di Roma non supportato dal browser', causa);
    }
    const trimestre = Math.floor((mese - 1) / 3);
    return trimestre === 0 ? { anno: anno - 1, trimestre: 4 } : { anno, trimestre };
}
