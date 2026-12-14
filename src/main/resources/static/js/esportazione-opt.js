import { mostraEsito } from './esiti-form.js';

/** Accetta soltanto l'allegato CSV datato dal server, mai una pagina di login o un errore JSON. */
async function scaricaAnagrafica() {
    const risposta = await fetch('/api/opt/anagrafica.csv', {
        headers: { Accept: 'text/csv' }, cache: 'no-store', signal: AbortSignal.timeout(30_000)
    });
    const tipo = risposta.headers.get('Content-Type')?.split(';')[0].trim().toLowerCase();
    const allegato = risposta.headers.get('Content-Disposition') ?? '';
    const nome = /^attachment;\s*filename="(PICUS_OPT_\d{4}-\d{2}-\d{2}\.csv)"$/i.exec(allegato)?.[1];
    if (risposta.status !== 200 || risposta.redirected || tipo !== 'text/csv' || !nome) {
        throw new Error('Anagrafica OPT non disponibile.');
    }
    const csv = await risposta.blob();
    if (!csv.size) throw new Error('File CSV vuoto.');
    const link = document.createElement('a');
    link.download = nome;
    const url = URL.createObjectURL(csv);
    try {
        link.href = url;
        link.click();
    } finally {
        // Il browser deve aver iniziato il download prima che si rilasci l'URL temporaneo.
        setTimeout(() => URL.revokeObjectURL(url), 1000);
    }
    return nome;
}

/** Il download riguarda l'intera anagrafica del Banco, indipendentemente dallo stato della lista. */
export function collegaEsportazioneOpt() {
    const pulsante = document.getElementById('esporta-opt');
    if (!pulsante) return;
    const esito = document.getElementById('esporta-opt-esito');
    pulsante.disabled = false;
    pulsante.addEventListener('click', async () => {
        if (pulsante.getAttribute('aria-busy') === 'true') return;
        pulsante.setAttribute('aria-busy', 'true');
        mostraEsito(esito, 'Preparazione del CSV…');
        try {
            const nome = await scaricaAnagrafica();
            mostraEsito(esito, 'Download avviato per ' + nome + '.');
        } catch {
            mostraEsito(esito, 'Esportazione non riuscita. Riprova con «Esporta anagrafica OPT».', { errore: true });
        } finally {
            pulsante.removeAttribute('aria-busy');
        }
    });
}
