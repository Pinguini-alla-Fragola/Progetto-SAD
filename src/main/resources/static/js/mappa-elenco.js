import { el, elSvg } from './dom.js';
import { classificaComuneSuMappa, descriviConteggiVoce, normalizzaChiaveComune } from './mappa-dati.js';
import { vaiA } from './mappa-movimento.js';
import { calcolaViewBoxComune, VIEWBOX_COMPLETO } from './mappa-vista.js';

const TASTI_ELENCO = ['ArrowDown', 'ArrowUp', 'Home', 'End', 'Escape'];

function mostraFiltroAttivo(mappa) {
    const filtro = mappa.dom.filtroAttivo;
    const selezionato = mappa.stato.comuneSelezionato;
    if (!filtro) return;
    if (!selezionato) {
        filtro.hidden = true;
        filtro.replaceChildren();
        return;
    }
    const voce = mappa.riepilogo.mappaPerChiave.get(selezionato);
    const infoComune = voce || mappa.metaPerChiave.get(selezionato);
    const label = infoComune ? `${infoComune.nome}${infoComune.territorio ? ' · ' + infoComune.territorio : ''}` : selezionato;
    const dettaglio = voce
        ? `${voce.isRichiesta ? 'Stesso comune' : 'Comune limitrofo'} · ${descriviConteggiVoce(voce)}`
        : '0 erogatori locali compatibili';
    const resetBtn = el('button', 'Mostra tutti i candidati', 'btn btn-secondary btn-sm');
    resetBtn.type = 'button';
    resetBtn.addEventListener('click', () => selezionaComune(mappa, null));
    filtro.replaceChildren(el('span', `Filtro attivo su ${label} (${dettaglio}).`), resetBtn);
    filtro.hidden = false;
}

/** Il comune selezionato risulta premuto sulla mappa e nell'elenco; sotto la mappa compare il filtro attivo. */
function aggiornaSelezioneVisiva(mappa) {
    const selezionato = mappa.stato.comuneSelezionato;
    for (const [chiave, pathEl] of mappa.poligoniPerChiave) {
        pathEl.setAttribute('aria-pressed', chiave === selezionato ? 'true' : 'false');
        pathEl.classList?.toggle?.('comune-selezionato', chiave === selezionato);
    }
    for (const [chiave, btn] of mappa.bottoniElenco) {
        btn.setAttribute('aria-pressed', chiave === (selezionato ?? '') ? 'true' : 'false');
    }
    mostraFiltroAttivo(mappa);
}

/** Confine evidenziato, inquadratura e strade del comune appena selezionato. */
function mostraComuneSelezionato(mappa) {
    const { dom: { confineAttivo, svg }, stradeComune } = mappa;
    const meta = mappa.metaPerChiave.get(mappa.stato.comuneSelezionato);
    const comuniTarget = meta ? stradeComune.comuniDaCaricare(meta) : [];
    stradeComune.aggiornaRitaglio(comuniTarget);
    if (meta?.pathD) {
        confineAttivo?.replaceChildren(elSvg('path', { class: 'mappa-confine-evidenziato', d: meta.pathD }));
        svg?.classList?.add?.('mappa-con-selezione');
    }
    if (meta?.bounds) vaiA(mappa, calcolaViewBoxComune(meta.bounds), '');
    if (meta?.codiceIstat && !mappa.stradeVista) void stradeComune.carica(meta, comuniTarget);
}

/**
 * Seleziona un comune, o lo deseleziona se era già selezionato o se la chiave è vuota.
 *
 * @param {object} mappa stato condiviso della mappa
 * @param {string | null} chiave codice del comune
 * @param {boolean | {notifica?: boolean, ripristinaVista?: boolean}} [opzioni] true o false valgono come notifica
 */
export function selezionaComune(mappa, chiave, opzioni = true) {
    const opts = typeof opzioni === 'boolean' ? { notifica: opzioni } : (opzioni || {});
    const normalizzata = chiave ? normalizzaChiaveComune(chiave) : null;
    const { stato } = mappa;
    // Toccare un altro comune chiude il pannello dell'icona aperta.
    mappa.pannello?.chiudi({ restituisciFocus: false });
    stato.comuneSelezionato = normalizzata && stato.comuneSelezionato === normalizzata ? null : normalizzata;
    aggiornaSelezioneVisiva(mappa);
    if (stato.comuneSelezionato) {
        mostraComuneSelezionato(mappa);
    } else {
        mappa.stradeComune.pulisci();
        if (opts.ripristinaVista !== false && mappa.poligoniPerChiave.size) {
            vaiA(mappa, mappa.riepilogo.localiTotali > 0 || stato.viewBoxZona.width < VIEWBOX_COMPLETO.width
                ? stato.viewBoxZona : VIEWBOX_COMPLETO, 'zona');
        }
    }
    if (opts.notifica !== false) mappa.onSelezionaComune(stato.comuneSelezionato);
}

/** Nome del comune e numero di erogatori compatibili, sopra la mappa. */
export function mostraTooltip(mappa, voceOmeta) {
    const tooltip = mappa.dom.tooltip;
    if (!tooltip || !voceOmeta) return;
    tooltip.textContent = Array.isArray(voceOmeta.locali)
        ? `${voceOmeta.nome}: ${descriviConteggiVoce(voceOmeta)}`
        : `${voceOmeta.nome}: nessun erogatore compatibile`;
    tooltip.hidden = false;
}

export function evidenziaComune(mappa, chiave) {
    for (const [codice, nodo] of mappa.poligoniPerChiave) nodo.classList?.toggle?.('comune-indicato', codice === chiave);
}

function pulsanteComune(mappa, voce) {
    const btn = el('button', null, 'mappa-comune-btn');
    btn.type = 'button';
    btn.dataset.comuneChiave = voce.chiave;
    const info = classificaComuneSuMappa(voce);
    const titolo = [voce.nome, voce.territorio ? voce.territorio : '', voce.isRichiesta ? 'Comune della richiesta' : 'Comune limitrofo']
        .filter(Boolean).join(' · ');
    const dettaglio = `${info.haConfermato ? 'Disponibilità confermata · ' : ''}${descriviConteggiVoce(voce)}`;
    btn.append(el('span', voce.nome, 'mappa-comune-titolo'), el('span', String(voce.locali.length), 'mappa-comune-numero'));
    btn.setAttribute('aria-label', `${titolo} · ${dettaglio}`);
    btn.addEventListener('click', () => selezionaComune(mappa, voce.chiave));
    return btn;
}

/** Frecce, Inizio e Fine si spostano tra i comuni dell'elenco; Esc toglie il filtro. */
function gestisciTastiElenco(mappa, elenco, event) {
    if (!TASTI_ELENCO.includes(event.key)) return;
    if (event.key === 'Escape') {
        selezionaComune(mappa, null);
        return;
    }
    const lista = Array.from(elenco.querySelectorAll('button'));
    const corrente = lista.indexOf(document.activeElement);
    if (corrente < 0 || !lista.length) return;
    event.preventDefault();
    let prossimo = corrente;
    if (event.key === 'ArrowDown') prossimo = (corrente + 1) % lista.length;
    else if (event.key === 'ArrowUp') prossimo = (corrente - 1 + lista.length) % lista.length;
    else if (event.key === 'Home') prossimo = 0;
    else if (event.key === 'End') prossimo = lista.length - 1;
    lista[prossimo]?.focus?.();
}

/** Elenco dei comuni accanto alla mappa: alternativa da tastiera alla selezione sui confini. */
export function costruisciElencoComuni(mappa) {
    const elenco = mappa.dom.elencoComuni;
    if (!elenco) return;
    mappa.bottoniElenco.clear();
    const btnTutti = el('button', null, 'mappa-comune-btn');
    btnTutti.type = 'button';
    btnTutti.dataset.comuneChiave = '';
    btnTutti.append(el('span', 'Tutti', 'mappa-comune-titolo'), el('span', String(mappa.candidati.length), 'mappa-comune-numero'));
    btnTutti.addEventListener('click', () => selezionaComune(mappa, null));
    mappa.bottoniElenco.set('', btnTutti);
    const pulsanti = [btnTutti];
    for (const voce of mappa.riepilogo.comuniRilevanti) {
        const btn = pulsanteComune(mappa, voce);
        mappa.bottoniElenco.set(voce.chiave, btn);
        pulsanti.push(btn);
    }
    elenco.onkeydown = event => gestisciTastiElenco(mappa, elenco, event);
    elenco.replaceChildren(...pulsanti);
    aggiornaSelezioneVisiva(mappa);
}
