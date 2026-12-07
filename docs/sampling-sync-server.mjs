// Skizze: An die bestehende Deno-/TubeHaus-API haengen (Muster wie services/tubehaus).
// In-Memory oder Datei unter dem bestehenden Datenverzeichnis.
// MERGE-REGELN: identisch zu sync.js der Erweiterung (kommutativ, idempotent, Tombstones).
let state = { history: {}, tombstones: {} };

export async function handleSync(req) {
  const incoming = await req.json();               // SyncPayload der App/Erweiterung
  state = mergeServer(state, incoming);            // gleiche Regeln wie SamplingMerge
  return Response.json(state);                     // kanonisch serialisieren!
}