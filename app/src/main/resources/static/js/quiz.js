import { h, icon } from "./dom.js";
import { api } from "./api.js";
import { refreshRewards } from "./rewards.js";

export const TYPE_LABELS = {
  "mcq": "Pick one",
  "fill-blank": "Fill in the blank",
  "predict-output": "Predict the output",
  "order": "Put in order",
  "spot-the-bug": "Spot the bug",
};

export async function renderQuiz(container, topicId, chat, showSection, onProgress) {
  container.replaceChildren(h("p", { class: "loading" }, "Getting your check ready…"));
  const attempt = await api.quiz(topicId);
  const readers = new Map();

  const total = attempt.questions.length;
  const fieldsets = attempt.questions.map((q, i) => questionFieldset(q, i, readers));
  const counter = h("span", { class: "quiz-count", "aria-live": "polite" });
  const dots = h("span", { class: "quiz-dots", "aria-hidden": "true" }, fieldsets.map(() => h("span")));
  const prev = h("button", { type: "button", class: "button", onclick: () => show(at - 1) }, icon("arrow-left"), "Previous");
  const next = h("button", { type: "button", class: "button button-primary", onclick: () => show(at + 1) }, "Next question", icon("arrow-right"));
  const submitButton = h("button", { type: "submit", class: "button button-primary" }, icon("send"), "Check my answers");
  const hints = questionHints((qid, level) => api.quizHint(topicId, attempt.seed, qid, level), showSection);
  const askHint = () => hints.ask(attempt.questions[at].id, fieldsets[at]).then(updateHint);
  const hintButton = h("button", { type: "button", class: "button button-quiet", onclick: askHint });
  // The chat's hint button asks about the question on screen too, never about anything else.
  function updateHint() {
    const qid = attempt.questions[at].id;
    hints.label(hintButton, qid);
    chat?.setHintSource?.({ label: `Hint for question ${at + 1}`, disabled: hints.used(qid) >= HINT_LEVELS, ask: askHint });
  }
  const pager = h("div", { class: "quiz-pager" }, prev, counter, dots, h("span", { class: "spacer" }), hintButton, next, submitButton);
  const form = h("form", { class: "quiz", onsubmit: submit },
    h("p", { class: "quiz-intro" },
      `${total} questions, one at a time. You need ${attempt.passPercent}% to pass. Each try shows a fresh mix, so retrying is fine.`),
    fieldsets, pager);
  container.replaceChildren(form);
  let at = 0;

  function show(i) {
    at = Math.max(0, Math.min(total - 1, i));
    fieldsets.forEach((f, j) => { f.hidden = j !== at; });
    prev.disabled = at === 0;
    next.hidden = at === total - 1;
    submitButton.hidden = at !== total - 1;
    counter.textContent = `Question ${at + 1} of ${total}`;
    updateHint();
    [...dots.children].forEach((d, j) => { d.className = j === at ? "is-current" : readers.get(attempt.questions[j].id)() !== undefined ? "is-answered" : ""; });
    fieldsets[at].classList.remove("slide-in");
    void fieldsets[at].offsetWidth;
    fieldsets[at].classList.add("slide-in");
    fieldsets[at].querySelector("input, textarea, button")?.focus({ preventScroll: true });
  }
  show(0);

  async function submit(event) {
    event.preventDefault();
    if (at < total - 1) {
      show(at + 1);
      return;
    }
    const answers = readAnswers(readers);
    const button = submitButton;
    button.disabled = true;
    try {
      const { result, progress } = await api.gradeQuiz(topicId, attempt.seed, answers);
      showResult(result, progress);
      onProgress();
      refreshRewards();
    } catch (error) {
      chat.say(`I couldn't grade that: ${error.message}`, { mood: "encouraging" });
      button.disabled = false;
    }
  }

  function showResult(result, progress) {
    chat?.setHintSource?.(null);
    fieldsets.forEach((f) => { f.hidden = false; });
    pager.hidden = true;
    form.querySelectorAll("input, textarea, button").forEach((el) => { el.disabled = true; });
    for (const graded of result.questions) {
      const fieldset = form.querySelector(`[data-qid="${CSS.escape(graded.id)}"]`);
      fieldset.append(h("div", { class: `verdict ${graded.correct ? "verdict-right" : "verdict-wrong"}` },
        h("strong", {}, graded.correct ? "Correct." : "Not quite."),
        graded.explain,
        !graded.correct && h("pre", {}, h("code", {}, `Answer: ${graded.expected}`)),
        !graded.correct && graded.reteach && h("p", {},
          h("a", { href: "#", onclick: (e) => { e.preventDefault(); showSection(graded.reteach); } },
            "Read that part of the KB page again"))));
    }
    const banner = h("div", { class: `quiz-result ${result.passed ? "quiz-result-pass" : "quiz-result-fail"}`, role: "status" },
      h("span", { class: "quiz-score" }, `${result.scorePercent}%`),
      h("span", {}, result.passed
        ? (progress.testsPassed ? "Check passed." : "Check passed. Now go fix the code.")
        : `You need ${attempt.passPercent}% to pass. Your best so far is ${progress.quizBest}%. The next step opens when you pass.`),
      h("button", { type: "button", class: "button", onclick: () => renderQuiz(container, topicId, chat, showSection, onProgress) },
        icon("rotate-ccw"), result.passed ? "Take another set" : "Try a new set"));
    form.prepend(banner);
    banner.scrollIntoView({ behavior: "smooth", block: "start" });
    if (result.passed) {
      if (!progress.testsPassed) chat.say(`${result.scorePercent}%! You know this. Open the Fix tab and get the checks green.`, { mood: "cheering" });
    } else {
      chat.say([`${result.scorePercent}% this time. Close!`,
        `Have another look at: ${result.weakConcepts.join(", ")}. Then try a new set.`], { mood: "encouraging" });
    }
  }
}

/** Each question has two hints: where the KB page explains it, then one that narrows the answer down. */
export const HINT_LEVELS = 2;

/**
 * Hints for the questions of one attempt, about each question only. {@code fetchHint(questionId, level)} asks the
 * server; each hint shows inside that question's box, with a link to the KB part it names.
 */
export function questionHints(fetchHint, showSection) {
  const levels = new Map();
  const used = (qid) => levels.get(qid) ?? 0;
  return {
    used,
    label(button, qid) {
      const n = used(qid);
      button.replaceChildren(icon("lightbulb"), n >= HINT_LEVELS ? "No more hints" : `Hint ${n + 1} of ${HINT_LEVELS}`);
      button.disabled = n >= HINT_LEVELS;
      button.setAttribute("aria-label", n >= HINT_LEVELS ? "No more hints for this question" : `Hint ${n + 1} of ${HINT_LEVELS} for this question`);
    },
    async ask(qid, fieldset) {
      const level = used(qid) + 1;
      if (level > HINT_LEVELS) return;
      const hint = await fetchHint(qid, level);
      levels.set(qid, level);
      let box = fieldset.querySelector(".question-hints");
      if (!box) {
        box = h("div", { class: "question-hints", role: "status" });
        fieldset.append(box);
      }
      box.append(h("p", { class: "question-hint" }, icon("lightbulb"), h("span", {}, hint.text),
        level === 1 && hint.reteach && showSection && h("a", { href: "#", onclick: (e) => { e.preventDefault(); showSection(hint.reteach); } }, "Read that part")));
    },
  };
}

export function questionFieldset(q, i, readers) {
  const { node, read } = QUESTION[q.type](q, i);
  readers.set(q.id, read);
  return h("fieldset", { class: "question", "data-qid": q.id },
    h("legend", {}, `${i + 1}. ${q.type === "fill-blank" ? (q.goal ?? "Fill in the missing part of this line.") : q.prompt} `,
      h("span", { class: "question-type" }, TYPE_LABELS[q.type])), node);
}

export function readAnswers(readers) {
  const answers = {};
  for (const [id, read] of readers) {
    const value = read();
    if (value !== undefined) answers[id] = value;
  }
  return answers;
}

export const QUESTION = {
  "mcq": (q, i) => {
    const name = `q${i}`;
    const looksLikeCode = q.choices.some((choice) => /[;(){}"=]|^\w+\.\w+$/.test(choice));
    const node = h("div", { role: "radiogroup" }, q.choices.map((choice, c) =>
      h("label", { class: "choice" }, h("input", { type: "radio", name, value: c }),
        looksLikeCode ? h("code", {}, choice) : h("span", {}, choice))));
    return { node, read: () => {
      const picked = node.querySelector("input:checked");
      return picked ? Number(picked.value) : undefined;
    } };
  },
  "fill-blank": (q, i) => {
    const [before, after] = q.prompt.split("___");
    const input = h("input", { class: "blank-input", type: "text", name: `q${i}`, "aria-label": "Your answer for the blank", autocomplete: "off", spellcheck: "false" });
    return { node: h("p", {}, h("code", {}, before), input, h("code", {}, after ?? "")), read: () => input.value };
  },
  "predict-output": (q, i) => {
    const area = h("textarea", { class: "output-input", name: `q${i}`, "aria-label": "What the program prints", spellcheck: "false" });
    return { node: h("div", {}, h("pre", {}, h("code", {}, q.code)), area), read: () => area.value };
  },
  "order": (q) => {
    const list = h("ol", { class: "order-list" });
    let dragged;
    const move = (item, delta) => {
      const items = [...list.children];
      const target = items.indexOf(item) + delta;
      if (target < 0 || target >= items.length) return;
      if (delta < 0) list.insertBefore(item, items[target]);
      else list.insertBefore(item, items[target].nextSibling);
      item.querySelector(delta < 0 ? ".up" : ".down").focus();
    };
    q.items.forEach((text, index) => {
      const item = h("li", { class: "order-item", draggable: "true", "data-index": index },
        h("code", {}, text),
        h("button", { type: "button", class: "icon-button up", "aria-label": `Move up: ${text}`, onclick: () => move(item, -1) }, icon("arrow-up")),
        h("button", { type: "button", class: "icon-button down", "aria-label": `Move down: ${text}`, onclick: () => move(item, 1) }, icon("arrow-down")));
      item.addEventListener("dragstart", () => { dragged = item; item.classList.add("dragging"); });
      item.addEventListener("dragend", () => item.classList.remove("dragging"));
      item.addEventListener("dragover", (e) => {
        e.preventDefault();
        if (!dragged || dragged === item) return;
        const box = item.getBoundingClientRect();
        list.insertBefore(dragged, e.clientY < box.top + box.height / 2 ? item : item.nextSibling);
      });
      list.append(item);
    });
    return { node: list, read: () => [...list.children].map((li) => Number(li.dataset.index)) };
  },
  "spot-the-bug": (q, i) => {
    const name = `q${i}`;
    const node = h("div", { class: "line-pick", role: "radiogroup" }, q.code.replace(/\n$/, "").split("\n").map((line, n) =>
      h("label", {}, h("span", { class: "line-no" }, String(n + 1)), h("input", { type: "radio", name, value: n + 1, "aria-label": `Line ${n + 1}` }), h("code", {}, line))));
    return { node, read: () => {
      const picked = node.querySelector("input:checked");
      return picked ? Number(picked.value) : undefined;
    } };
  },
};
