import test from "node:test";
import assert from "node:assert/strict";
import { audit } from "./formula-data.mjs";
import { readFileSync } from "node:fs";
import vm from "node:vm";

function sample(sampleId, boardId, x, latex = "x", reviewed = true) {
    return JSON.stringify({version:1, sampleId, boardId, savedAtMs:1000, latex, reviewed,
        strokes:[{id:7, brush:"BALLPOINT", baseSize:4, colorArgb:-1, opacity:1,
            points:[{x,y:1,pressure:0.5,timestampMs:10},{x:x+2,y:4,pressure:0.7,timestampMs:20}]}]});
}

test("reject malformed rows, empty ink and invalid pressure with source lines", () => {
    const row = sample("a",1,1);
    const report = audit(["{", row.replace(/"points":\[.*\]/,'"points":[]}]'),
        row.replace("0.5","1.5"), row]);
    assert.deepEqual(report.errors.map(e=>e.line), [1,2,3]);
    assert.match(report.errors[1].reason,/точек/);
    assert.equal(report.ready.length,1);
});

test("merge exports, prefer reviewed, never count pending labels", () => {
    const report = audit([sample("a",1,1,null,false),sample("a",1,1),
        sample("b",1,1),sample("c",1,3,null,false),sample("d",1,5,"x",false)]);
    assert.equal(report.repeatedIds,1);
    assert.equal(report.duplicateInk,1);
    assert.equal(report.ready.length,1);
    assert.equal(report.unlabeled,1);
    assert.equal(report.unreviewed,1);
});

test("exclude conflicting labels and reused IDs with changed ink", () => {
    const report = audit([sample("a",1,0),sample("a",1,0,"y"),
        sample("b",2,4),sample("c",2,4,"z"),sample("d",3,1),sample("d",3,2)]);
    assert.equal(report.errors.length,3);
    assert.equal(report.ready.length,0);
});

test("identical traces link boards, split independent of row order, retain Long IDs", () => {
    const lines = [sample("a",1,0),sample("b",2,0),sample("c",2,4),sample("d",1,8),
        sample("e",3,10).replace('"boardId":3','"boardId":9223372036854775807')];
    const {ready} = audit(lines);
    assert.deepEqual(ready,audit(lines.toReversed()).ready);
    assert.equal(ready.length,4);
    assert.equal(new Set(ready.slice(0,3).map(r=>r.group)).size,1);
    assert.equal(ready[3].group,"9223372036854775807");
});

test("offline annotation to audit, conflicts cancel the whole import, editing resets review", async () => {
    const html = readFileSync(new URL("./formulas.html",import.meta.url),"utf8");
    const elements = {};
    const ctx = new Proxy({}, {get:()=>()=>{}});
    const document = {querySelector:s=>elements[s]??={getContext:()=>ctx,width:1600,height:580}};
    const env = vm.createContext({document,window:{},confirm:()=>false});
    vm.runInContext(html.split("<script>")[1].split("</script>")[0],env);
    const load = text=>elements["#files"].onchange({target:{files:[{text:async()=>text}]}});
    const read = ()=>vm.runInContext("rows.map(serialize)",env);
    const raw = sample("a",1,1,null,false).replace(',"reviewed":false',"")
        .replace('"boardId":1','"boardId":9223372036854775807');
    await load(raw);
    const label = '\\sum_{n=1}^{\\infty} "ряд" \n$&';
    const edit = value=>elements["#latex"].oninput({target:{value}});
    edit(label);
    elements["#reviewed"].onchange({target:{checked:true}});
    await load(raw);
    const saved = read()[0];
    assert.equal(JSON.parse(saved).latex,label);
    assert.equal(audit(read()).ready[0].group,"9223372036854775807");
    await load(sample("b",2,4)+"\n"+raw.replace("null",'"y"'));
    assert.equal(read().length,1);
    edit("x");
    assert.equal(audit(read()).unreviewed,1);
    await load(saved.replace(JSON.stringify(label),'"x"'));
    assert.equal(audit(read()).ready.length,1);
    assert.equal(read()[0].match(/"reviewed":/g).length,1);
});

test("all three partitions remain disjoint by board", () => {
    const lines = Array.from({length:200},(_,i)=>sample(String(i),Math.floor(i/2),i));
    const {ready} = audit(lines);
    assert.equal(ready.length,200);
    assert.equal(new Set(ready.map(r=>r.split)).size,3);
    assert.equal(new Set(ready.map(r=>r.group+":"+r.split)).size,100);
});
