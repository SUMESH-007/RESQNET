import { Link } from "react-router-dom";
import { useSeo } from "../lib/hooks";
import { Badge, Button, Card } from "../components/ui";
import { Icon } from "../components/icons";

type Resource = {
  slug: string;
  title: string;
  metaTitle: string;
  description: string;
  eyebrow: string;
  intro: string;
  sections: Array<{ heading: string; body: string; points?: string[] }>;
  samples: Array<{ q: string; a: string }>;
  related: Array<{ to: string; label: string }>;
};

const resources: Resource[] = [
  {
    slug: "interview-questions",
    title: "Interview questions to practise before campus placements",
    metaTitle: "Interview Questions for Freshers (India) — Interview Arena",
    description: "Original HR, technical, aptitude and resume-based interview questions for Indian students and fresh graduates, with answer guidance.",
    eyebrow: "Interview questions",
    intro: "Job interviews for freshers usually test a small set of signals: whether you can explain your own work, reason through a problem, communicate clearly, and show that you can learn. Use these question groups to practise out loud, not just read answers.",
    sections: [
      { heading: "Start with your own resume", body: "Most interviews begin with questions drawn directly from your resume. For every project, be able to state the problem, your specific contribution, one technical decision and one challenge. If you cannot explain a line item, remove it or prepare an honest answer.", points: ["Walk me through your resume.", "What was your role in this project?", "Why did you choose this technology?", "What would you improve if you had another month?"] },
      { heading: "HR and behavioural questions", body: "Prepare concrete stories for teamwork, conflict, feedback and failure. Use the STAR structure: Situation, Task, Action, Result. Keep each story under two minutes and be specific about your own action.", points: ["Tell me about yourself.", "Describe a difficult team situation.", "What is a weakness you are working on?", "Why should we hire you as a fresher?"] },
      { heading: "Technical fundamentals", body: "For entry-level roles, interviewers often prefer clear fundamentals over buzzwords. Revise one language, basic data structures, SQL joins, HTTP basics, Git and the concepts behind your projects. Practise explaining each idea in plain language.", points: ["Difference between a process and a thread?", "What does an inner join return?", "How does binary search work?", "Why is HTTP PUT idempotent?"] },
      { heading: "Questions to ask the interviewer", body: "Prepare two or three genuine questions about the role, team, onboarding or technology. Avoid questions whose answers are easily found on the company website. Good questions show curiosity without sounding demanding.", points: ["What does a typical first-month project look like?", "How does the team review and test code?", "What skills separate a good intern from a great one here?"] },
    ],
    samples: [
      { q: "Tell me about yourself.", a: "Use 60–90 seconds: who you are, your course, one relevant project and its outcome, the skills you enjoy, and why this role interests you. Do not recite your resume line by line." },
      { q: "Your resume shows no internship. What now?", a: "Be honest, then redirect to projects, coursework, volunteering or self-study. Describe what you built, what you learned and how it applies to the role. Never invent experience." },
      { q: "Why should we hire you?", a: "Give evidence, not adjectives. Name a problem you have already worked through, a skill you applied, and how you respond to feedback. Then connect it to the role’s first tasks." },
    ],
    related: [
      { to: "/resources/hr-interview-preparation", label: "HR interview preparation" },
      { to: "/resources/technical-interview-preparation", label: "Technical interview preparation" },
      { to: "/resources/aptitude-preparation", label: "Aptitude preparation" },
    ],
  },
  {
    slug: "hr-interview-preparation",
    title: "HR interview preparation that sounds like you",
    metaTitle: "HR Interview Preparation for Freshers — Interview Arena",
    description: "Prepare HR interview answers for freshers using the STAR method, honest examples and clear structure.",
    eyebrow: "HR interview preparation",
    intro: "HR interviews are not a test of perfect answers. Interviewers are checking whether you can communicate clearly, take responsibility, work with others and behave professionally. Rehearsed scripts often sound worse than honest, structured examples.",
    sections: [
      { heading: "Use STAR for experience questions", body: "STAR gives your answer a shape: Situation, Task, Action, Result. Spend one sentence on the situation and task, most of the answer on your specific action, and finish with a result or lesson. Keep it under two minutes.", points: ["Situation: a college fest website, a group project, a part-time job.", "Task: what you were responsible for.", "Action: what you personally did and why.", "Result: the outcome, number or lesson."] },
      { heading: "Prepare five flexible stories", body: "You do not need fifty answers. Prepare five real stories: a team conflict, a failure, a deadline, a time you learned quickly, and a time you helped someone. Each can be adapted to several questions.", points: ["Conflict or disagreement", "A missed deadline or mistake", "Learning a new tool quickly", "Handling feedback", "Working under pressure"] },
      { heading: "Answer weaknesses honestly", body: "Choose a real weakness that is not central to the job, explain the impact briefly, and describe a specific improvement action. Avoid disguised strengths such as “I work too hard” and avoid confessing a fatal flaw without a plan.", points: ["Name the weakness directly.", "Give a short example of its impact.", "State the action you now take.", "Mention evidence of improvement."] },
      { heading: "Practice out loud", body: "Reading an answer is not the same as saying it. Record yourself, check whether you ramble, and practise with a friend. Aim for a conversational pace, not a memorised performance. Adapt every sample answer to your real experience.", points: ["Time each answer.", "Remove filler and repeated phrases.", "Check that the result is concrete.", "Ask for one improvement at a time."] },
    ],
    samples: [
      { q: "Describe a time you handled a difficult team situation.", a: "Situation: two teammates disagreed on page structure and work stalled. Task: keep the deadline on track. Action: I set a short call, asked for must-have items, proposed a simple layout and documented the decision. Result: we shipped on time and the review had no layout changes." },
      { q: "What are your strengths and weaknesses?", a: "Strength: persistence with debugging, shown by tracing a failing API integration to a header mismatch. Weakness: spending too long solving problems alone; now I timebox, write down what I tried, and ask a specific question with evidence." },
      { q: "Where do you see yourself in three years?", a: "A realistic answer connects growth to the role: own small features end to end, strengthen testing and system design, contribute to reviews, and mentor juniors. Avoid naming a title only." },
    ],
    related: [
      { to: "/resources/interview-questions", label: "General interview questions" },
      { to: "/resources/technical-interview-preparation", label: "Technical interview preparation" },
      { to: "/resources/aptitude-preparation", label: "Aptitude preparation" },
    ],
  },
  {
    slug: "aptitude-preparation",
    title: "Aptitude preparation with worked explanations",
    metaTitle: "Aptitude Preparation for Placements — Interview Arena",
    description: "Prepare quantitative aptitude, reasoning and data interpretation for campus placements with methods and worked examples.",
    eyebrow: "Aptitude preparation",
    intro: "Aptitude tests reward accuracy and speed, but speed comes from recognising patterns rather than doing every calculation from scratch. Practise a small set regularly, review every mistake, and write down the method you want to reuse.",
    sections: [
      { heading: "Build a method bank", body: "For each topic, keep one page of formulas and one worked example. When you get a question wrong, record why: misread, wrong formula, calculation slip or time pressure. The reason determines what to practise next.", points: ["Percentages: convert to fractions where possible.", "Ratios: find one part, then scale.", "Time and work: add rates, do not add days.", "Speed: keep units consistent before calculating."] },
      { heading: "Practise under mild time pressure", body: "Start untimed to build accuracy. Then add a visible timer and a target pace. Do not sacrifice correctness for speed too early. Reviewing explanations is part of practice, not an optional extra.", points: ["Attempt a short set of 5–10 questions.", "Mark your confidence before checking.", "Review every wrong and guessed answer.", "Re-attempt the same topic after a day."] },
      { heading: "Data interpretation", body: "Read the chart title, units and labels before calculating. Estimate first to eliminate options, then calculate only what is needed. Watch for percentage change versus percentage points.", points: ["Note the base for every percentage.", "Check units: lakh, crore, thousands.", "Use approximation to eliminate options.", "Verify the question asked for increase, decrease or share."] },
      { heading: "Reasoning", body: "Logical reasoning improves with exposure to patterns. For series, check differences and ratios first. For syllogisms, draw simple sets rather than reasoning in your head. For direction questions, sketch the path and track net movement.", points: ["Write the differences between terms.", "Represent syllogisms as circles.", "For direction, mark north and track turns.", "For blood relations, draw a small family tree."] },
    ],
    samples: [
      { q: "A can finish a task in 12 days and B in 18 days. Working together, how long?", a: "Add rates: 1/12 + 1/18 = 5/36 per day. Time = 36/5 = 7.2 days. The common mistake is averaging 12 and 18." },
      { q: "Two dice are rolled. What is the probability of a sum of 7?", a: "There are 36 outcomes. Six sum to seven: (1,6), (2,5), (3,4), (4,3), (5,2), (6,1). Probability = 6/36 = 1/6." },
      { q: "Find the next term: 2, 6, 12, 20, 30, ?", a: "The terms are n(n+1): 1×2, 2×3, 3×4, 4×5, 5×6. Next is 6×7 = 42. Differences 4, 6, 8, 10 also reveal the pattern." },
    ],
    related: [
      { to: "/resources/interview-questions", label: "Interview question practice" },
      { to: "/resources/hr-interview-preparation", label: "HR interview preparation" },
      { to: "/resources/technical-interview-preparation", label: "Technical interview preparation" },
    ],
  },
  {
    slug: "technical-interview-preparation",
    title: "Entry-level technical interview preparation",
    metaTitle: "Technical Interview Preparation for Freshers — Interview Arena",
    description: "Prepare for entry-level technical interviews: fundamentals, projects, SQL, debugging and clear explanations.",
    eyebrow: "Technical interview preparation",
    intro: "Entry-level technical interviews usually test fundamentals and reasoning, not obscure frameworks. You are expected to explain your thinking, ask clarifying questions and write understandable code or pseudocode.",
    sections: [
      { heading: "Know your projects deeply", body: "For each project, prepare a two-minute explanation and be ready to go one level deeper. Interviewers often ask why you chose a database, how you handled errors, what you would change at scale and what you personally owned.", points: ["Problem and users", "Your specific contribution", "Architecture and one trade-off", "A bug you fixed and how you found it", "What you would improve next"] },
      { heading: "Revise core CS selectively", body: "Start with the concepts your target role actually uses. For most entry-level developer roles, that means one language, arrays and strings, basic complexity, SQL joins, HTTP, Git and OOP basics. Depth in a few areas beats shallow coverage of everything.", points: ["Arrays, strings, hash maps, stacks and queues", "Time and space complexity basics", "SQL joins, keys and null handling", "Processes, threads and memory", "HTTP status codes and REST basics"] },
      { heading: "Think aloud in problems", body: "Clarify inputs and edge cases first. Describe a brute-force approach, then improve it. State complexity before coding. If you get stuck, explain what you know and ask for a hint instead of going silent.", points: ["Restate the problem in your own words.", "Ask about empty inputs, duplicates and size.", "Start simple, then optimise.", "Test with a small example and an edge case."] },
      { heading: "Debugging and production scenarios", body: "For scenario questions, show a measurement-first approach: logs, metrics, recent deploys, database queries, reproduction. Avoid guessing at a fix before you can observe the problem.", points: ["What changed recently?", "What do logs and latency show?", "Can it be reproduced locally?", "How will you verify the fix?"] },
    ],
    samples: [
      { q: "Explain the difference between a process and a thread.", a: "A process is an isolated running program with its own memory. A thread is an execution unit inside a process that shares memory with sibling threads. Threads communicate faster but need synchronisation; processes are more isolated." },
      { q: "How does binary search work?", a: "On a sorted array, compare the target with the middle element. If it matches, return the index. If the target is smaller, search the left half; otherwise the right half. Each step halves the range, giving O(log n)." },
      { q: "An API became slow in production. What do you check?", a: "First confirm scope with latency and error metrics, then check recent deploys. Inspect slow queries and indexes, reproduce with a trace, and only then change code. Measure before and after to verify the fix." },
    ],
    related: [
      { to: "/resources/interview-questions", label: "General interview questions" },
      { to: "/resources/aptitude-preparation", label: "Aptitude preparation" },
      { to: "/resources/hr-interview-preparation", label: "HR interview preparation" },
    ],
  },
];

function ResourcePage({ slug }: { slug: string }) {
  const resource = resources.find((r) => r.slug === slug) ?? resources[0];
  useSeo({ title: resource.metaTitle, description: resource.description, path: `/resources/${resource.slug}` });
  return (
    <div className="mx-auto max-w-4xl px-4 py-12 sm:px-6">
      <Badge tone="cyan">{resource.eyebrow}</Badge>
      <h1 className="mt-4 text-3xl font-bold leading-tight tracking-tight sm:text-4xl">{resource.title}</h1>
      <p className="mt-4 text-sm leading-relaxed text-muted">{resource.intro}</p>
      <div className="mt-8 space-y-4">
        {resource.sections.map((section, i) => (
          <Card key={section.heading} className="p-5 sm:p-6">
            <div className="flex items-start gap-3">
              <span className="flex h-8 w-8 shrink-0 items-center justify-center rounded-lg bg-violet/10 text-[11px] font-bold text-violet-2">{String(i + 1).padStart(2, "0")}</span>
              <div>
                <h2 className="text-lg font-semibold">{section.heading}</h2>
                <p className="mt-1.5 text-sm leading-relaxed text-muted">{section.body}</p>
                {section.points && <ul className="mt-3 grid gap-1.5 text-xs text-muted sm:grid-cols-2">{section.points.map((p) => <li key={p} className="flex gap-2"><Icon name="check" size={13} className="mt-0.5 shrink-0 text-mint" />{p}</li>)}</ul>}
              </div>
            </div>
          </Card>
        ))}
      </div>

      <section className="mt-10">
        <h2 className="text-xl font-semibold">Worked examples</h2>
        <p className="mt-1 text-xs text-faint">Original study examples. Adapt them to your own experience.</p>
        <div className="mt-4 space-y-2.5">
          {resource.samples.map((s, i) => (
            <details key={i} className="group surface rounded-xl px-5 py-4">
              <summary className="flex cursor-pointer list-none items-center justify-between gap-3 text-sm font-medium text-ivory">{s.q}<Icon name="close" size={14} className="shrink-0 rotate-45 text-faint transition-transform group-open:rotate-0" /></summary>
              <p className="mt-2.5 text-xs leading-relaxed text-muted">{s.a}</p>
            </details>
          ))}
        </div>
      </section>

      <div className="mt-10 rounded-2xl border border-violet/30 bg-gradient-to-br from-violet/15 to-transparent p-6 sm:p-8">
        <h2 className="text-xl font-bold">Practise this with feedback</h2>
        <p className="mt-1.5 max-w-xl text-sm text-muted">Interview Arena turns these topics into scored practice sessions with explanations, XP and readiness analytics. Free to start.</p>
        <div className="mt-4 flex flex-wrap gap-2">
          <Link to="/signup"><Button>Start practising free</Button></Link>
          <Link to="/login"><Button variant="secondary">Log in</Button></Link>
        </div>
        <p className="mt-3 text-[10px] text-faint">No placement guarantees. Automated feedback is a study aid, not a professional assessment.</p>
      </div>

      <div className="mt-8">
        <p className="text-xs font-semibold uppercase tracking-wider text-faint">Related resources</p>
        <div className="mt-2 flex flex-wrap gap-3 text-sm">
          {resource.related.map((r) => <Link key={r.to} to={r.to} className="text-violet-2 underline-offset-2 hover:underline">{r.label} →</Link>)}
        </div>
      </div>
    </div>
  );
}

export function InterviewQuestionsResource() { return <ResourcePage slug="interview-questions" />; }
export function HrResource() { return <ResourcePage slug="hr-interview-preparation" />; }
export function AptitudeResource() { return <ResourcePage slug="aptitude-preparation" />; }
export function TechnicalResource() { return <ResourcePage slug="technical-interview-preparation" />; }
