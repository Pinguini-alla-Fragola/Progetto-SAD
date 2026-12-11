/** Indirizzo della foto di un'OPT: la versione nel parametro cambia l'indirizzo quando cambia la foto. */
export const urlFotoOpt = (id, versione) =>
    `/api/erogatori/opt/${encodeURIComponent(id)}/foto?v=${encodeURIComponent(versione)}`;
