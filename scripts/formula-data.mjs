// Node 24+. Keep the original JSON for output so Android Long values never round.
import { createHash } from "node:crypto";
import { readFileSync, mkdirSync, writeFileSync } from "node:fs";
import { join } from "node:path";

const hash = text => createHash("sha256").update(text).digest("hex");
function check(ok, reason) {
    if (!ok) throw Error(reason);
}

function parse(raw, line) {
    const obj = JSON.parse(raw, (key, value, context) => {
        if (key !== "boardId" && key !== "id") return value;
        check(typeof value === "number" && /^-?\d+$/.test(context.source), "Неверный ID");
        return context.source;
    });
    check(obj?.version === 1 && typeof obj.sampleId === "string" && obj.sampleId.trim()
        && obj.boardId && Number.isSafeInteger(obj.savedAtMs), "Неверный заголовок записи");
    check(obj.latex === null || typeof obj.latex === "string", "Неверное поле latex");
    const label = obj.latex?.trim() || "";
    check(obj.reviewed === undefined || typeof obj.reviewed === "boolean", "Неверное поле reviewed");
    check(!obj.reviewed || (label && !label.startsWith("$")), "Проверьте подпись LaTeX");
    check(Array.isArray(obj.strokes) && obj.strokes.length, "Нет штрихов");
    const ink = obj.strokes.map(s => {
        check(s.id && ["BALLPOINT","HIGHLIGHTER"].includes(s.brush) &&
            Number.isFinite(s.baseSize) && s.baseSize > 0 && Number.isInteger(s.colorArgb) &&
            Number.isFinite(s.opacity) && s.opacity >= 0 && s.opacity <= 1, "Неверная кисть или ID");
        check(Array.isArray(s.points) && s.points.length, "Штрих без точек");
        return s.points.map(p => {
            check(Number.isFinite(p.x) && Number.isFinite(p.y) && Number.isFinite(p.pressure)
                && p.pressure >= 0 && p.pressure <= 1 && Number.isSafeInteger(p.timestampMs)
                && p.timestampMs >= 0, "Неверные данные точки");
            return [p.x,p.y,p.pressure,p.timestampMs];
        });
    });
    return {raw, line, id:obj.sampleId, board:obj.boardId, label, reviewed:obj.reviewed === true,
        fingerprint:hash(JSON.stringify(ink))};
}

export function audit(lines) {
    const errors = [], byId = new Map(), traces = new Map(), parents = new Map();
    let repeatedIds = 0, duplicateInk = 0, unlabeled = 0, unreviewed = 0;
    function root(board) {
        while (parents.has(board)) board = parents.get(board);
        return board;
    }
    // Keep copies in one partition even if the same ink appears on multiple boards.
    function link(a,b) {
        const [first,second] = [root(a),root(b)].sort();
        if (first !== second) parents.set(second,first);
    }
    lines.forEach((raw,i) => {
        if (!raw.trim()) return;
        const line = i+1;
        let row;
        try { row = parse(raw,line); }
        catch (e) {
            errors.push({line,reason:e instanceof SyntaxError ? "Повреждён JSON" : e.message});
            return;
        }
        const prev = byId.get(row.id);
        if (prev) {
            repeatedIds++;
            if (prev.fingerprint !== row.fingerprint || prev.board !== row.board) {
                traces.get(prev.fingerprint).invalid = true;
                errors.push({line,reason:"Изменились штрихи или доска для ID из строки " + prev.line});
                return;
            }
        } else byId.set(row.id,row);
        const trace = traces.get(row.fingerprint);
        if (!trace) {
            traces.set(row.fingerprint,{best:row,invalid:false});
            return;
        }
        if (!prev) duplicateInk++;
        const best = trace.best;
        link(best.board,row.board);
        if (row.label && best.label && row.label !== best.label) {
            trace.invalid = true;
            errors.push({line,reason:"Конфликт подписи со строкой " + best.line});
        }
        const rank = r => r.reviewed ? 2 : r.label ? 1 : 0;
        if (rank(row) > rank(best) || (rank(row) === rank(best) && row.id < best.id)) trace.best = row;
    });
    const ready = [];
    for (const {best,invalid} of traces.values()) {
        if (invalid) continue;
        if (!best.label) { unlabeled++; continue; }
        if (!best.reviewed) { unreviewed++; continue; }
        const group = root(best.board);
        const bucket = parseInt(hash("infcanvas-v1:"+group).slice(0,8),16) % 10;
        ready.push({id:best.id,group,split:bucket === 0 ? "test" : bucket === 1 ? "dev" : "train",raw:best.raw});
    }
    ready.sort((a,b)=>a.id < b.id ? -1 : a.id > b.id ? 1 : 0);
    return {errors,repeatedIds,duplicateInk,unlabeled,unreviewed,ready};
}

if (import.meta.main) {
    const [file,destination] = process.argv.slice(2);
    if (!file) throw Error("node scripts/formula-data.mjs collection.jsonl [новая-папка]");
    const {ready,errors,...counts} = audit(readFileSync(file,"utf8").replace(/^\uFEFF/,"").split(/\r?\n/));
    const parts = ["train","dev","test"].map(name=>[name,ready.filter(r=>r.split===name)]);
    console.log("Проверенных уникальных формул",ready.length,counts);
    for (const {line,reason} of errors) console.error("Строка",line,reason);
    for (const [name,rows] of parts) console.log(name,rows.length);
    if (errors.length) process.exitCode = 1;
    else if (parts.some(([,rows])=>!rows.length)) {
        console.warn("Есть пустые части. Нужны дополнительные независимые доски. Выгрузка пропущена.");
        if (destination) process.exitCode = 1;
    } else if (destination) {
        mkdirSync(destination);
        for (const [name,rows] of parts) {
            writeFileSync(join(destination,name+".jsonl"),rows.map(r=>r.raw+"\n").join(""),{flag:"wx"});
        }
    }
}
