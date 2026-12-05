import { el } from './dom.js';

/** Campioni della legenda sempre presenti; quelli dello stato dei contatti si aggiungono solo quando servono. */
const VOCI_FISSE = Object.freeze([
    { classe: 'mappa-campione-richiesta', testo: 'Richiesta' },
    { classe: 'mappa-campione-limitrofo', testo: 'Comuni vicini' },
    { classe: 'mappa-campione-sede mappa-campione-opt', testo: 'OPT' },
    { classe: 'mappa-campione-sede mappa-campione-municipio', testo: 'Operatori esterni (municipio)' },
    { classe: 'mappa-campione-sede mappa-campione-banco', testo: 'Operatori interni (Banco)' }
]);

function mostraSottotitolo(sottotitolo, riepilogo) {
    if (!sottotitolo) return;
    const voceRichiesta = riepilogo.mappaPerChiave.get(riepilogo.chiaveRichiesta);
    const desc = [voceRichiesta?.nome || riepilogo.chiaveRichiesta, voceRichiesta?.territorio].filter(Boolean).join(' · ');
    sottotitolo.textContent = desc ? `Comune della richiesta: ${desc}` : '';
}

function mostraStatoVuoto(statoVuoto, riepilogo) {
    if (!statoVuoto) return;
    if (riepilogo.localiTotali === 0) {
        statoVuoto.hidden = false;
        statoVuoto.textContent = riepilogo.remotiTotali > 0
            ? 'Nessun erogatore locale. Puoi usare il Centro PICUS a distanza.'
            : 'Nessun erogatore locale o a distanza al momento.';
    } else {
        statoVuoto.hidden = true;
        statoVuoto.textContent = '';
    }
}

function mostraLegenda(legenda, riepilogo) {
    if (!legenda) return;
    const voci = [...VOCI_FISSE];
    if (riepilogo.confermatiLocaliTotali) voci.push({ classe: 'mappa-campione-confermato', testo: 'Disponibile' });
    if (riepilogo.comuniRilevanti.some(v => !v.isRichiesta && v.locali.length > 0 && v.nonDisponibili === v.locali.length)) {
        voci.push({ classe: 'mappa-campione-non-disponibile', testo: 'Non disponibile' });
    }
    legenda.replaceChildren(...voci.map(v => {
        const li = el('li', null, 'mappa-legenda-voce');
        li.append(el('span', null, 'mappa-campione ' + v.classe), document.createTextNode(v.testo));
        return li;
    }));
}

/**
 * Sottotitolo, stato vuoto e legenda della mappa: dipendono solo dal riepilogo dei candidati e si scrivono prima
 * che la cartografia arrivi.
 */
export function mostraIntestazioneMappa({ sottotitolo, statoVuoto, legenda }, riepilogo) {
    mostraSottotitolo(sottotitolo, riepilogo);
    mostraStatoVuoto(statoVuoto, riepilogo);
    mostraLegenda(legenda, riepilogo);
}
