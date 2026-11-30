import { api } from "./api.js";
import { h, icon, toast, reducedMotion, TEAM } from "./dom.js";
import { byte } from "./byte.js";
import { bus } from "./events.js";
import { glow, xpFloat } from "./celebrate.js";

let last;
let lastGrade;

/**
 * Reads the career summary and the all-time quiz grade, updates the top bar, and celebrates anything new since the
 * last read. Grading a check or a review calls this, so the grade in the top bar is always current.
 */
export async function refreshRewards() {
  let summary;
  const gradeLoad = api.grades().catch(() => null);
  try {
    summary = await api.career();
  } catch {
    return null;
  }
  const grades = await gradeLoad;
  renderTopbar(summary, grades?.overall ?? null);
  if (last) celebrate(last, summary);
  last = summary;
  bus.dispatchEvent(new CustomEvent("career", { detail: summary }));
  return summary;
}

function gradeStat(grade) {
  if (!grade || grade.answered === 0) return null;
  const changed = lastGrade && (lastGrade.correct !== grade.correct || lastGrade.answered !== grade.answered);
  lastGrade = grade;
  return h("span", { class: `stat stat-grade ${changed && !reducedMotion() ? "is-changed" : ""}`, "aria-hidden": "true",
      title: `Quiz grade: ${grade.correct} of ${grade.answered} answers correct` },
    icon("circle-check"), `${grade.percent}%`);
}

function renderTopbar(summary, grade) {
  const { level, streak } = summary;
  const gradeLabel = grade && grade.answered > 0
    ? ` Quiz grade ${grade.percent}%, ${grade.correct} of ${grade.answered} answers correct.` : "";
  const span = level.nextLevelXp - level.levelStartXp;
  const into = level.xp - level.levelStartXp;
  const slot = document.getElementById("career-chip");
  slot.replaceChildren(
    h("a", { class: "career-chip", href: "/career", "aria-label": `${level.title}, level ${level.level}, ${level.xp} XP, ${streak.current} day streak.${gradeLabel} Open your career page.` },
      gradeStat(grade),
      h("span", { class: "stat stat-level", "aria-hidden": "true" }, icon("star"), `Lv ${level.level}`,
        h("span", { class: "stat-title" }, level.title),
        h("span", { class: "xp-bar" }, h("span", { class: "xp-bar-fill", style: `width:${Math.round((into / span) * 100)}%` }))),
      h("span", { class: `stat stat-streak ${streak.activeToday ? "is-active" : ""}`, "aria-hidden": "true" }, icon("flame"), String(streak.current))));
}

function celebrate(before, after) {
  // Switching course changes the XP, level and ladder shown, but nothing was earned: no celebration.
  if (before.level.courseId !== after.level.courseId) return;
  const gained = after.level.xp - before.level.xp;
  if (gained > 0) {
    xpFloat(gained);
    toast(`+${gained} XP`);
  }
  if (after.level.title !== before.level.title) {
    promotion(after.level);
  } else if (after.level.level > before.level.level) {
    glow();
    toast(`Level ${after.level.level}! Keep going.`);
  }
  if (after.streak.activeToday && !before.streak.activeToday) {
    toast(`Day ${after.streak.current} of your streak. Nice!`);
  }
  const had = new Set(before.kudos.filter((k) => k.earned).map((k) => k.id));
  const fresh = after.kudos.filter((k) => k.earned && !had.has(k.id));
  if (fresh.some((k) => k.id === "java-pro")) launched();
  for (const kudos of fresh) {
    toast(`Shabaash from ${TEAM[kudos.from]?.name.split(" ")[0] ?? kudos.from}: ${kudos.title}. ${kudos.message}`);
  }
}

/** The capstone is done: Spoke launched in Bramford, and the offer letter is ready. */
function launched() {
  const dialog = h("dialog", { class: "promotion launch", "aria-labelledby": "launch-title" },
    byte("cheering", "", { size: "lg" }),
    h("p", { class: "eyebrow" }, "CAPSTONE closed"),
    h("h2", { id: "launch-title" }, "Spoke is live in Bramford!"),
    h("p", {}, `Tsunade: "You built it from the design doc to the last green check. I have something for you."`),
    h("div", { class: "button-row launch-actions" },
      h("a", { class: "button button-primary button-big", href: "/offer", onclick: () => dialog.close() }, "Open your offer letter", icon("arrow-right")),
      h("form", { method: "dialog" }, h("button", { class: "button button-quiet" }, "Later"))));
  if (!reducedMotion()) dialog.classList.add("promotion-animate");
  document.body.append(dialog);
  dialog.addEventListener("close", () => dialog.remove());
  dialog.showModal();
  dialog.querySelector("a")?.focus();
  glow();
}

function promotion(level) {
  // The promotion comes from the course's lead: Tsunade at Spoke, Kavya at Dhaaga & Co.
  const lead = TEAM.maya?.name ?? "Your lead";
  const thanks = lead === "Tsunade" ? "Thanks, Lady Tsunade" : `Thanks, ${lead.split(" ")[0]}`;
  const dialog = h("dialog", { class: "promotion", "aria-labelledby": "promotion-title" },
    byte("idle", "", { size: "lg" }),
    h("h2", { id: "promotion-title" }, `You're now a ${level.title}!`),
    h("p", {}, `${lead}: "Your work has been great. Congratulations on the promotion. On to the next ticket!"`),
    h("form", { method: "dialog" }, h("button", { class: "button button-primary button-big", autofocus: true }, thanks)));
  if (!reducedMotion()) dialog.classList.add("promotion-animate");
  document.body.append(dialog);
  dialog.addEventListener("close", () => dialog.remove());
  dialog.showModal();
  glow();
}
