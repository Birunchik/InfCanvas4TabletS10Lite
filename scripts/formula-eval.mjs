import {readFileSync,writeFileSync} from "node:fs";
import {createHash} from "node:crypto";

// Compare LaTeX structure, not algebraic equivalence. Tokenize before dropping spaces.
export function tokens(source) {
    let s = source.trim();
    for (const [left,right] of [["$$","$$"],["$","$"],["\\[","\\]"],["\\(","\\)"]]) {
        if (s.startsWith(left) && s.endsWith(right) && s.length >= left.length+right.length) {
            s = s.slice(left.length,-right.length);
            break;
        }
    }
    const result = [];
    let textDepth = 0, pendingText = false;
    for (let t of s.match(/\\[a-zA-Z]+|\\.|./gsu) ?? []) {
        if (textDepth) {
            if (t === "{") textDepth++;
            if (t === "}") textDepth--;
        } else {
            if (/^\s$/u.test(t) || ["\\left","\\right","\\,","\\;","\\!","\\quad","\\qquad"].includes(t)) continue;
            if (pendingText && t === "{") textDepth = 1;
            pendingText = ["\\text","\\textrm","\\textnormal","\\mbox"].includes(t);
            if (t === "\\dfrac" || t === "\\tfrac") t = "\\frac";
        }
        result.push(t);
    }
    return result;
}

function distance(a,b) {
    const costs = Array.from({length:b.length+1},(_,i)=>i);
    for (const x of a) {
        let diag = costs[0]++;
        for (let j=1; j<=b.length; j++) {
            const up = costs[j];
            costs[j] = Math.min(up+1,costs[j-1]+1,diag+Number(x!==b[j-1]));
            diag = up;
        }
    }
    return costs[b.length];
}

function summary(values) {
    values.sort((a,b)=>a-b);
    const percentile = p => values[Math.ceil(values.length*p)-1] ?? null;
    return {n:values.length,p50:percentile(0.5),p95:percentile(0.95)};
}

function keyed(rows) {
    const result = new Map();
    for (const row of rows) {
        if (typeof row.sampleId !== "string" || !row.sampleId.trim() || result.has(row.sampleId)
            || typeof row.latex !== "string") throw Error("Проверьте sampleId, повторы и поле latex");
        result.set(row.sampleId,row);
    }
    return result;
}

const features = {sum:["\\sum"],fraction:["\\frac"],index:["_"],power:["^"],
    signs:["+","-","=","\\pm","\\le","\\ge","<",">"],root:["\\sqrt"],limit:["\\lim"]};

export function score(gold, predictions) {
    const refs = keyed(gold), answers = keyed(predictions);
    if (!refs.size) throw Error("Нет эталонов");
    const inference = [], total = [], savings = [];
    for (const [id,row] of answers) {
        if (!refs.has(id)) throw Error("Неизвестный sampleId " + id);
        for (const key of ["inferenceMs","manualMs","totalMs"]) {
            if (key in row && (!Number.isFinite(row[key]) || row[key]<0)) throw Error("Некорректное время " + id);
        }
        if (row.totalMs < row.inferenceMs) throw Error("Общее время меньше времени модели");
        if ("inferenceMs" in row) inference.push(row.inferenceMs);
        if ("totalMs" in row) total.push(row.totalMs);
        if ("manualMs" in row && "totalMs" in row) savings.push(row.manualMs-row.totalMs);
    }
    const byFeature = {}, errors = [];
    let strictCorrect = 0, correct = 0, tokenEdits = 0, referenceTokens = 0;
    for (const [sampleId,ref] of refs) {
        const expected = tokens(ref.latex);
        if (!expected.length || ref.reviewed !== true) throw Error("Непроверенный эталон " + sampleId);
        const predicted = answers.get(sampleId)?.latex ?? "";
        const edits = distance(expected,tokens(predicted));
        if (ref.latex === predicted) strictCorrect++;
        if (!edits) correct++;
        tokenEdits += edits;
        referenceTokens += expected.length;
        const tags = [];
        for (const [tag,markers] of Object.entries(features)) {
            if (!markers.some(m=>expected.includes(m))) continue;
            tags.push(tag);
            const group = byFeature[tag] ??= {total:0,correct:0};
            group.total++;
            if (!edits) group.correct++;
        }
        if (edits) errors.push({sampleId,expected:ref.latex,predicted,edits,tags});
    }
    return {total:refs.size,missing:refs.size-answers.size,strictCorrect,correct,accuracy:correct/refs.size,
        tokenEdits,referenceTokens,tokenErrorRate:tokenEdits/referenceTokens,byFeature,
        inferenceMs:summary(inference),totalMs:summary(total),manualMinusTotalMs:summary(savings),errors};
}

if (import.meta.main) {
    const [referenceFile,answerFile,model,destination] = process.argv.slice(2);
    if (!destination) throw Error("node scripts/formula-eval.mjs dev.jsonl answers.jsonl model-version report.json");
    const reference = readFileSync(referenceFile,"utf8");
    const parse = text => text.replace(/^\uFEFF/,"").split(/\r?\n/).filter(s=>s.trim()).map(s=>JSON.parse(s));
    const {errors,...results} = score(parse(reference),parse(readFileSync(answerFile,"utf8")));
    const referenceSha256 = createHash("sha256").update(reference).digest("hex");
    writeFileSync(destination,JSON.stringify({model,referenceSha256,...results,errors},null,2)+"\n",{flag:"wx"});
    console.log({model,referenceSha256,...results});
}
