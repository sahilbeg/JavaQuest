import { h, icon } from "./dom.js";
import { api } from "./api.js";
import { byte, HELPER } from "./byte.js";
import { questionFieldset, questionHints, readAnswers } from "./quiz.js";
import { refreshRewards } from "./rewards.js";

const VERDICTS = {
  GOOD: ["All three right. This one is sticking. It comes back in a while.", "cheering"],
  HARD: ["Two of three. It comes back sooner so it sticks.", "encouraging"],
  AGAIN: ["This one slipped a bit. It's on your weak list and comes back tomorrow.", "encouraging"],
};

export async function renderReview(view, catalog, id) {
  const topic = catalog.topics.find((t) => t.id === id);
  const [attempt, summary] = await Promise.all([api.review(id), api.career().catch(() => null)]);
  const place = reviewPlace(summary, id);
  const readers = new Map();
  const hints = questionHints((qid, level) => api.reviewHint(id, attempt.seed, qid, level), null);
  const withHint = (q, i) => {
    const fieldset = questionFieldset(q, i, readers);
    const button = h("button", { type: "button", class: "button button-quiet question-hint-button" });
    button.onclick = () => hints.ask(q.id, fieldset).then(() => hints.label(button, q.id));
    hints.label(button, q.id);
    fieldset.append(button);
    return fieldset;
  };
  const form = h("form", { class: "quiz", onsubmit: submit },
    attempt.questions.map(withHint),
    h("button", { type: "submit", class: "button button-primary" }, icon("send"), "Check my answers"));

  view.replaceChildren(h("div", { class: "review-page" },
    h("p", { class: "key" }, place ? `Review ${place.number} of ${place.total} today · ${topic?.ticket.key ?? ""}` : `Review · ${topic?.ticket.key ?? ""}`),
    place && h("div", { class: "review-progress", role: "progressbar", "aria-label": "Today's reviews",
        "aria-valuemin": 0, "aria-valuemax": place.total, "aria-valuenow": place.number - 1,
        "aria-valuetext": `${place.number - 1} of ${place.total} done` },
      h("span", { style: `width: ${((place.number - 1) / place.total) * 100}%` })),
    h("h1", {}, topic?.ticket.title ?? id),
    h("div", { class: "board-greeting" }, byte("idle"),
      h("p", {}, h("strong", {}, `${HELPER.name}: `), "Three quick questions from a ticket you closed. No looking back at the KB page first!")),
    form));

  async function submit(event) {
    event.preventDefault();
    form.querySelector("button[type=submit]").disabled = true;
    const { result, grade } = await api.gradeReview(id, attempt.seed, readAnswers(readers));
    form.querySelectorAll("input, textarea, button").forEach((el) => { el.disabled = true; });
    for (const graded of result.questions) {
      form.querySelector(`[data-qid="${CSS.escape(graded.id)}"]`).append(
        h("div", { class: `verdict ${graded.correct ? "verdict-right" : "verdict-wrong"}` },
          h("strong", {}, graded.correct ? "Correct." : "Not quite."), graded.explain,
          !graded.correct && h("pre", {}, h("code", {}, `Answer: ${graded.expected}`))));
    }
    const [text, mood] = VERDICTS[grade];
    const bar = view.querySelector(".review-progress");
    if (place && bar) {
      bar.firstChild.style.width = `${(place.number / place.total) * 100}%`;
      bar.setAttribute("aria-valuenow", place.number);
      bar.setAttribute("aria-valuetext", `${place.number} of ${place.total} done`);
    }
    const left = await reviewsLeft(id);
    form.prepend(h("div", { class: `quiz-result ${grade === "AGAIN" ? "quiz-result-fail" : "quiz-result-pass"}`, role: "status" },
      byte(mood, ""), h("span", {}, text, left.length > 0 && ` ${left.length} more ${left.length === 1 ? "review is" : "reviews are"} due today.`),
      left.length > 0
        ? h("a", { class: "button button-primary", href: `/review/${left[0].id}` }, `Next review: ${left[0].key}`, icon("arrow-right"))
        : h("a", { class: "button", href: "/career" }, "All reviews done. Back to your career page")));
    form.scrollIntoView({ behavior: "smooth", block: "start" });
    refreshRewards();
  }
  return () => {};
}

/** The reviews still due today, apart from the one just answered. If the list can't load, there are none to offer. */
async function reviewsLeft(id) {
  try {
    const summary = await api.career();
    return (summary.reviewsDue ?? []).filter((r) => r.id !== id);
  } catch {
    return [];
  }
}

/** Where this review sits in today's list: the ones answered today, then this one. Null when it isn't due today. */
function reviewPlace(summary, id) {
  const due = summary?.reviewsDue ?? [];
  if (!due.some((r) => r.id === id)) return null;
  const done = summary.reviewsDoneToday ?? 0;
  return { number: done + 1, total: done + due.length };
}
