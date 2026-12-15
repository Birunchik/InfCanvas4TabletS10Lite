import test from "node:test";
import assert from "node:assert/strict";
import {match} from "./formula-match.mjs";
import {score} from "./formula-eval.mjs";

function row(sampleId,boardId,latex,lines) {
    return {sampleId,boardId,latex,reviewed:true,
        strokes:lines.map(line=>({points:line.map(([x,y])=>({x,y}))}))};
}
const train = [row("a",1,"+",[[[0,2],[4,2]],[[2,0],[2,4]]]),
    row("b",1,"-",[[[0,2],[4,2]]]),row("c",1,".",[[[2,2]]])];

test("translated, scaled and reordered strokes match without using query labels", () => {
    const queries = [row("x",2,"-",[[[20,10],[20,18]],[[24,14],[20,14],[16,14]]]),
        row("y",2,"+",[[[1,2],[9,2]]]),row("z",2,"?",[[[0,0]]])];
    const answers = match(train,queries);
    assert.deepEqual(answers.map(r=>r.latex),["+","-","."]);
    assert.equal(answers[0].similarity,1);
    assert.equal(score(queries,answers).correct,0);
});

test("refuse overlapping boards, repeated IDs and unverified training labels", () => {
    const other = row("x",2,"x",[[[0,1]]]);
    assert.throws(()=>match(train,[train[0]]));
    assert.throws(()=>match(train,[{...other,boardId:1}]));
    assert.throws(()=>match(train,[{...other,sampleId:"a"}]));
    assert.throws(()=>match([{...train[0],reviewed:false}],[other]));
});
