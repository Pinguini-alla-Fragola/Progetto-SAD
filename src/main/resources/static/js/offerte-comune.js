/** Parti comuni alle viste delle offerte OPT lato organizzazione e lato Banco. */
import { leggiMisurePerId } from './catalogo-condiviso.js';
import { el } from './dom.js';
import { registraErrore } from './registro-errori.js';

export const URL_RUBRICA_OPT = '/api/utenze/rubrica?ruolo=OPT';

export function mostraErroriForm(form, campi) {
    let primo = null;
    for (const [campo, testo] of Object.entries(campi || {})) {
        const controllo = form.elements?.[campo] ?? form.querySelector(`[name="${campo}"]`);
        const msg = el('span', testo, 'picus-errore');
        msg.setAttribute('role', 'alert');
        if (controllo) {
            controllo.setAttribute('aria-invalid', 'true');
            (controllo.closest?.('label') ?? controllo.parentElement ?? form).append(msg);
            if (!primo) primo = controllo;
        } else {
            form.querySelector('.form-submit')?.append(msg);
        }
    }
    primo?.focus?.();
}

export function descrizioneModalita(tramiteProfessionista) {
    return tramiteProfessionista ? 'Tramite professionista esterno' : 'Direttamente dall’organizzazione';
}

export function risolviEtichettaMisura(misuraId, mappaMisure) {
    const id = String(misuraId);
    const trovata = mappaMisure.get(id);
    if (trovata) {
        return {
            titolo: `${trovata.dati.codice} · ${trovata.dati.nome}`,
            codice: trovata.dati.codice,
            nome: trovata.dati.nome,
            attiva: Boolean(trovata.attiva)
        };
    }
    return {
        titolo: `Misura #${id}`,
        codice: '#' + id,
        nome: 'Misura non disponibile',
        attiva: false
    };
}

export async function risolviMisureSconosciute(offerte, mappaMisure) {
    const mancanti = [...new Set(
        (offerte || [])
            .map(o => String(o.misuraId))
            .filter(id => id && !mappaMisure.has(id))
    )];
    if (mancanti.length === 0) return;
    try {
        const { trovate } = await leggiMisurePerId(mancanti);
        for (const [id, misura] of trovate) mappaMisure.set(id, misura);
    } catch (causa) {
        // Le misure non risolte restano indicate con il solo identificativo, come per una lettura fallita.
        registraErrore('Nomi delle misure non disponibili', causa);
    }
}
