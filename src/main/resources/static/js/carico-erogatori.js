import { el } from './dom.js';
import { chiaveContatto } from './contatti-erogatori.js';
import { iscrivi, segnalaIndietro } from './aggiornamenti.js';
import { seguiDatiDellaPagina } from './pagina-aggiornata.js';

/** I filtri della mappa e dell'elenco non cambiano la graduatoria restituita dal Banco. */
export function quadroCarichi(candidati) {
    const voci = new Map(candidati.map((c, ordine) => [chiaveContatto(c.erogatore), { ...c, ordine }]));
    const completo = voci.size === candidati.length && candidati.every(c =>
        Number.isSafeInteger(c.caricoAppuntamenti) && c.caricoAppuntamenti >= 0
        && Number.isSafeInteger(c.praticheDaFissare) && c.praticheDaFissare >= 0
        && typeof c.caricoMinore === 'boolean');
    return {
        aggiornato: completo,
        posizione: c => voci.get(chiaveContatto(c.erogatore)).ordine,
        voce: c => voci.get(chiaveContatto(c.erogatore))
    };
}

/** Stesso testo su ogni sede e in elenco. L'assenza del dato non indica zero impegni. */
export function mostraCarico(nodo, candidato, quadro) {
    const voce = quadro.voce(candidato);
    if (!quadro.aggiornato || !voce) {
        nodo.textContent = 'Carico non aggiornato';
        return;
    }
    const n = voce.caricoAppuntamenti;
    nodo.textContent = n + (n === 1 ? ' confermato' : ' confermati') + ' · ' + voce.praticheDaFissare + ' da fissare';
    if (voce.caricoMinore) nodo.append(el('span', 'Carico minore', 'carico-minore'));
}

/** Guida disponibile anche a mappa intera, dove l'elenco non è visibile. */
export function guidaCarico(riprova) {
    const box = el('div', null, 'guida-carico');
    const guida = el('details');
    const titolo = el('summary', 'Come si confrontano i carichi?');
    guida.append(titolo,
        el('p', 'Prima il comune della richiesta, poi i limitrofi. A distanza solo nei casi previsti, esaurite le soluzioni locali. Nella stessa area gli operatori interni ed esterni del Banco precedono le OPT.'),
        el('p', 'A parità di area e categoria precede chi ha meno confermati. «Carico minore» indica tutti i minimi se nel gruppo qualcuno ne ha di più, anche fuori dai filtri. A pari merito seguono nome e identificativo. Zero impegni non significa disponibilità.'),
        el('p', 'I confermati, su tutte le misure, diminuiscono appena passa l’ora di inizio o in caso di annullamento. Ogni pratica da fissare conta una volta fino alla conferma, al rifiuto della pratica o all’annullamento. Non cambia l’ordine. I contatori non si azzerano a mezzanotte.'));
    const avviso = el('div', null, 'avviso-carico');
    avviso.setAttribute('role', 'status');
    const pulsante = el('button', 'Riprova', 'btn btn-secondary btn-sm');
    pulsante.type = 'button';
    pulsante.addEventListener('click', riprova);
    avviso.append(el('span', 'Carichi non aggiornati.'), pulsante);
    box.append(guida, avviso);
    return { box, aggiorna: quadro => {
        if (quadro.aggiornato && document.activeElement === pulsante) titolo.focus({ preventScroll: true });
        avviso.hidden = quadro.aggiornato;
    } };
}

// Solo un cambiamento degli erogatori o delle loro opzioni richiede il normale riallineamento della pagina.
const firma = candidati => JSON.stringify(candidati.map(c => JSON.stringify(c.erogatore)).sort());

/**
 * Segue tutte le pratiche visibili al Banco. L'istante del prossimo ricalcolo dipende dall'orologio del
 * server. Il browser misura solo il tempo trascorso e non modifica mai i conteggi autonomamente.
 * La prima sottoscrizione precede la prima GET, così non si perdono segnali durante il caricamento.
 */
export function seguiCarichi(pagina, leggi, { segui = iscrivi, ora = () => performance.now() } = {}) {
    let timer;
    let versione = 0;
    let riferimento;
    let pubblica;
    const partenza = ora();
    const seguiti = seguiDatiDellaPagina(['catalogo', 'utenze', 'richieste'], () => rileggi(true), pagina, {
        segui: (temi, aggiorna) => segui(temi, aggiorna, { alRitorno: true })
    });

    function programma(dati, da) {
        const attesa = dati[0]?.ricalcoloTraMs;
        if (!Number.isSafeInteger(attesa) || attesa <= 0) return;
        // Per scadenze oltre il limite di setTimeout si rilegge prima, senza anticipare lo zero.
        const ritardo = Math.max(1, Math.min(2_147_483_647, attesa - (ora() - da)));
        timer = setTimeout(() => rileggi(false), ritardo);
    }

    async function rileggi(daSegnale) {
        clearTimeout(timer);
        const corrente = ++versione;
        const da = ora();
        try {
            const dati = await leggi();
            if (corrente !== versione) return riferimento;
            const nuova = firma(dati);
            if (nuova !== riferimento) {
                pubblica(null);
                if (!daSegnale) segnalaIndietro();
                return nuova;
            }
            pubblica(dati);
            programma(dati, da);
        } catch {
            if (corrente === versione) pubblica(null);
        }
        return riferimento;
    }

    return {
        avvia(candidati, aggiorna) {
            pubblica = aggiorna;
            riferimento = firma(candidati);
            programma(candidati, partenza);
            return seguiti.mostrati(riferimento);
        },
        riprova: () => rileggi(false)
    };
}
