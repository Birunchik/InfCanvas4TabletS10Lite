import test from "node:test";
import assert from "node:assert/strict";
import { score, tokens } from "./formula-eval.mjs";

const gold = [
    {sampleId:"a", reviewed:true, latex:"\\sum_{n=1}^{\\infty} \\frac{1}{n^2}"},
    {sampleId:"b", reviewed:true, latex:"x-y"},
    {sampleId:"c", reviewed:true, latex:"x^2"}
];

test("ignore layout only, retain meaningful tokens", () => {
    assert.deepEqual(tokens("$ \\left( \\dfrac{1}{n} \\right) $"),tokens("(\\frac{1}{n})"));
    assert.notDeepEqual(tokens("\\sin x"),tokens("\\sinx"));
    assert.notDeepEqual(tokens("x_{12}"),tokens("x_12"));
    assert.notDeepEqual(tokens("\\text{a b}"),tokens("\\text{ab}"));
    assert.notDeepEqual(tokens("x+y"),tokens("y+x"));
    assert.notDeepEqual(tokens("\\leftarrow"),tokens("arrow"));
});

test("match by ID, count missing answers, keep timing separate", () => {
    const r = score(gold, [
        {sampleId:"b",latex:"x+y",inferenceMs:22},
        {sampleId:"a",latex:gold[0].latex.replace(" ",""),inferenceMs:10,totalMs:1200,manualMs:1500}
    ]);
    assert.equal(r.correct,1);
    assert.equal(r.total,3);
    assert.equal(r.missing,1);
    assert.equal(r.strictCorrect,0);
    assert.equal(r.tokenEdits,4);
    assert.deepEqual(r.inferenceMs,{n:2,p50:10,p95:22});
    assert.deepEqual(r.manualMinusTotalMs,{n:1,p50:300,p95:300});
    assert.equal(r.byFeature.sum.correct,1);
    assert.equal(r.byFeature.fraction.total,1);
    assert.equal(r.errors[0].sampleId,"b");
});

test("refuse mixed, duplicate, empty, unverified and impossible timings", () => {
    const pred = {sampleId:"a",latex:"x"};
    for (const rows of [[pred,pred],[{...pred,sampleId:"extra"}],[{...pred,inferenceMs:-1}],
        [{...pred,inferenceMs:5,totalMs:4}]]) assert.throws(()=>score(gold,rows));
    assert.throws(()=>score([],[]));
    assert.throws(()=>score([{...gold[0],reviewed:false}],[]));
    assert.throws(()=>score([...gold,gold[0]],[]));
});
