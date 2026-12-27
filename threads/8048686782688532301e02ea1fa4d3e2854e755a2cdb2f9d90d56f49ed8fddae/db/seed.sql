-- Repeatable seed content. Uses INSERT OR IGNORE so it can be rerun.
INSERT OR IGNORE INTO categories (id, name, slug, description, icon_key, sort_order, is_active) VALUES
  ('hr-interview', 'HR Interview', 'hr-interview', 'Behavioural and HR questions asked in campus placements.', 'users', 1, 1),
  ('technical-interview', 'Technical Interview', 'technical-interview', 'Core software engineering concepts and interview scenarios.', 'code', 2, 1),
  ('aptitude', 'Aptitude', 'aptitude', 'Quantitative aptitude, data interpretation and timed tests.', 'calculator', 3, 1),
  ('coding', 'Coding', 'coding', 'Reasoning and pseudocode exercises; no code is executed on the server.', 'terminal', 4, 1),
  ('communication', 'Communication', 'communication', 'Spoken and written workplace communication practice.', 'message', 5, 1),
  ('logical-reasoning', 'Logical Reasoning', 'logical-reasoning', 'Patterns, sequences, syllogisms and puzzles.', 'brain', 6, 1),
  ('sql-databases', 'SQL and Databases', 'sql-databases', 'Queries, joins, keys and database design.', 'database', 7, 1),
  ('cs-fundamentals', 'CS Fundamentals', 'cs-fundamentals', 'Operating systems, networking, DSA and OOP basics.', 'layers', 8, 1),
  ('resume-based', 'Resume-Based Interview', 'resume-based', 'Questions that interviewers ask about your resume.', 'file-text', 9, 1);

INSERT OR IGNORE INTO questions (id, category_id, topic, question_text, question_type, difficulty, options, correct_answer, explanation, sample_answer, rubric, starter_code, is_premium, is_active, created_at, updated_at) VALUES
-- HR Interview
('q-hr-1', 'hr-interview', 'Introduction', 'Tell me about yourself.', 'long_text', 'beginner', NULL, NULL,
 'A strong introduction is a 60 to 90 second professional summary: who you are, what you studied, one or two relevant projects or skills, and why this role interests you. Avoid repeating your resume line by line.',
 'I am a final-year BCA student at a college in Pune, where I built a small attendance tracker with PHP and MySQL. That project taught me how to gather requirements and debug a real workflow. I enjoy backend logic and want to start my career as a junior developer, where I can learn from code reviews and contribute to production features.',
 '{"key_points":[{"point":"States education or current stage","keywords":["student","graduate","degree","college","bca","btech","bsc","bcom"]},{"point":"Mentions a project or relevant skill","keywords":["project","internship","built","created","skill","java","python","javascript","sql"]},{"point":"Connects to the target role","keywords":["role","developer","analyst","engineer","position","career"]},{"point":"Keeps a professional focus","keywords":["learn","contribute","grow","team","problem"]}],"min_words":50}',
 NULL, 0, 1, datetime('now'), datetime('now')),

('q-hr-2', 'hr-interview', 'Motivation', 'Why do you want to work in this role?', 'short_text', 'beginner', NULL, NULL,
 'Connect the role to your interests and evidence of preparation. Research the company and role; avoid answers that only mention salary or job security.',
 'I enjoy solving logic-heavy problems and I have practised SQL and Java through small projects. This role would let me work on real data-driven features while learning from experienced engineers. I am also drawn to your focus on building products for small businesses, which matches the kind of impact I want to have.',
 '{"key_points":[{"point":"Links interest to the role","keywords":["enjoy","interest","passion","motivated"]},{"point":"Cites evidence of preparation","keywords":["project","practice","course","learn","built"]},{"point":"Mentions growth or contribution","keywords":["learn","grow","contribute","impact","career"]}],"min_words":35}',
 NULL, 0, 1, datetime('now'), datetime('now')),

('q-hr-3', 'hr-interview', 'Teamwork', 'Describe a time you handled a difficult team situation.', 'scenario', 'intermediate', NULL, NULL,
 'Use the STAR structure: Situation, Task, Action, Result. Show what you personally did, keep blame out of the story, and finish with a concrete outcome or lesson.',
 'During a college fest website project, two teammates disagreed on the page structure and work stalled for two days. My task was to keep the deadline on track. I set up a 20-minute call, asked each person to list their must-have items, and we agreed on a simple layout with one flexible section. I documented the decision and reassigned one task. We shipped a day early and the client-facing review had no layout changes.',
 '{"key_points":[{"point":"Explains the situation and task","keywords":["situation","task","project","deadline","team"]},{"point":"Describes a personal action","keywords":["i asked","i organised","i scheduled","i suggested","i documented","i spoke"]},{"point":"Resolves the conflict constructively","keywords":["agreed","compromise","listen","decision","resolved"]},{"point":"States a result or lesson","keywords":["result","shipped","resolved","learned","outcome","completed"]}],"min_words":60}',
 NULL, 1, 1, datetime('now'), datetime('now')),

('q-hr-4', 'hr-interview', 'Self awareness', 'What are your strengths and weaknesses?', 'short_text', 'intermediate', NULL, NULL,
 'Choose a strength with evidence and a genuine weakness with a concrete improvement action. Avoid disguised strengths such as "I work too hard".',
 'My main strength is persistence with debugging. When an API integration failed during a project, I logged each request and traced the issue to a header mismatch. My weakness is that I used to spend too long trying to solve problems alone. I now timebox debugging to 30 minutes, write down what I tried, and ask a mentor or search official docs with a specific question.',
 '{"key_points":[{"point":"Names a strength with evidence","keywords":["strength","debug","persistent","team","learn","project"]},{"point":"Names a real weakness","keywords":["weakness","struggle","difficult","sometimes","used to"]},{"point":"Explains an improvement action","keywords":["now","action","improve","practice","ask","timebox"]}],"min_words":45}',
 NULL, 0, 1, datetime('now'), datetime('now')),

('q-hr-5', 'hr-interview', 'Career goals', 'Where do you see yourself in three years?', 'short_text', 'beginner', NULL, NULL,
 'Show realistic ambition that fits the role. Mention skills you want to build and the value you want to create, not a job title alone.',
 'In three years I want to be a dependable developer who can own a small feature end to end. I plan to strengthen my system design and testing skills, contribute to code reviews, and mentor juniors on the basics I am learning now. I would like to grow inside the same team if I am adding value there.',
 '{"key_points":[{"point":"Sets a realistic near-term goal","keywords":["three years","developer","engineer","analyst","own","lead"]},{"point":"Names skills to build","keywords":["learn","skill","design","testing","cloud","communication"]},{"point":"Connects growth to the organisation","keywords":["team","company","contribute","value","grow"]}],"min_words":35}',
 NULL, 1, 1, datetime('now'), datetime('now')),

('q-hr-6', 'hr-interview', 'Fit', 'Why should we hire you as a fresher?', 'short_text', 'intermediate', NULL, NULL,
 'Summarise your strongest evidence: relevant skills, a project outcome, willingness to learn, and how you fit the team. Keep it confident and specific.',
 'You should hire me because I have already worked through the problems this role starts with: I built a CRUD application, wrote SQL queries for reports, and learned to test edge cases after a bug reached a demo. I am honest about what I do not know and I learn quickly from feedback. I can contribute to small tasks from week one while growing into larger ownership.',
 '{"key_points":[{"point":"Cites relevant skills or projects","keywords":["project","built","sql","java","python","internship","skill"]},{"point":"Shows evidence of learning","keywords":["learn","feedback","practice","improve","quickly"]},{"point":"Explains value to the team","keywords":["team","contribute","value","help","fit"]}],"min_words":40}',
 NULL, 0, 1, datetime('now'), datetime('now')),

-- Technical Interview
('q-tech-1', 'technical-interview', 'Git', 'Which command creates a new branch and switches to it in one step?', 'mcq', 'beginner',
 '[{"key":"A","text":"git branch new-feature"},{"key":"B","text":"git checkout -b new-feature"},{"key":"C","text":"git merge new-feature"},{"key":"D","text":"git remote add new-feature"}]',
 'B', 'git checkout -b creates the branch and checks it out. The modern equivalent is git switch -c new-feature.', NULL, NULL, NULL, 0, 1, datetime('now'), datetime('now')),

('q-tech-2', 'technical-interview', 'HTTP', 'A server cannot find the requested resource. Which HTTP status is most appropriate?', 'mcq', 'beginner',
 '[{"key":"A","text":"200 OK"},{"key":"B","text":"301 Moved Permanently"},{"key":"C","text":"404 Not Found"},{"key":"D","text":"500 Internal Server Error"}]',
 'C', '404 means the server understood the request but the resource does not exist. 500 means the server failed while processing a valid request.', NULL, NULL, NULL, 0, 1, datetime('now'), datetime('now')),

('q-tech-3', 'technical-interview', 'Complexity', 'What is the time complexity of a loop that runs n times and contains another loop that runs n times?', 'mcq', 'intermediate',
 '[{"key":"A","text":"O(n)"},{"key":"B","text":"O(n log n)"},{"key":"C","text":"O(n^2)"},{"key":"D","text":"O(1)"}]',
 'C', 'The inner loop executes n times for each of the n outer iterations, giving n * n operations, which is O(n^2).', NULL, NULL, NULL, 0, 1, datetime('now'), datetime('now')),

('q-tech-4', 'technical-interview', 'REST', 'Why is HTTP PUT usually described as idempotent?', 'mcq', 'intermediate',
 '[{"key":"A","text":"It always returns 200"},{"key":"B","text":"Sending the same request again produces the same resource state"},{"key":"C","text":"It cannot modify data"},{"key":"D","text":"It encrypts the request body"}]',
 'B', 'Idempotency means repeating the same request has the same effect on the resource as sending it once. PUT replaces the resource with the supplied representation, so repeats converge to the same state.', NULL, NULL, NULL, 1, 1, datetime('now'), datetime('now')),

('q-tech-5', 'technical-interview', 'Operating systems', 'Explain the difference between a process and a thread.', 'short_text', 'intermediate', NULL, NULL,
 'A process is an isolated program instance with its own memory space. Threads are execution units inside a process that share its memory. Context switching between processes is heavier. Threads make communication cheap but require synchronisation.',
 'A process is a running program with its own memory space and resources. A thread is a smaller unit of execution inside a process, and threads in the same process share memory. Because of that sharing, threads communicate faster but need careful locking to avoid race conditions. A crash may affect the whole process, while separate processes are more isolated.',
 '{"key_points":[{"point":"Defines a process and memory isolation","keywords":["process","memory","isolated","program"]},{"point":"Defines threads as units inside a process","keywords":["thread","execution","share","within"]},{"point":"Mentions shared memory or synchronisation","keywords":["share","memory","lock","race","synchron"]},{"point":"Compares cost or isolation","keywords":["lighter","heavier","context switch","isolat","faster"]}],"min_words":45}',
 NULL, 0, 1, datetime('now'), datetime('now')),

('q-tech-6', 'technical-interview', 'Debugging', 'An API endpoint has become slow in production. What do you check first, and why?', 'scenario', 'advanced', NULL, NULL,
 'Start with measurement rather than guessing: logs, latency percentiles, error rates, database query plans and recent deploys. Isolate whether the slowdown is in the application, the database, or the network before changing code.',
 'I would first confirm the scope with latency percentiles and error logs, then check whether the slowdown started after a deploy. Next I would inspect the slowest database queries and whether an index is missing, because a small query change can cause a large regression. I would reproduce with a trace and only then change code, so we can verify the fix with a before-and-after measurement.',
 '{"key_points":[{"point":"Starts with measurement and logs","keywords":["logs","metric","latency","trace","monitor"]},{"point":"Checks recent changes","keywords":["deploy","release","change","recent"]},{"point":"Investigates database or query performance","keywords":["query","database","index","sql","explain"]},{"point":"Verifies the fix","keywords":["verify","measure","test","before","after"]}],"min_words":55}',
 NULL, 1, 1, datetime('now'), datetime('now')),

('q-tech-7', 'technical-interview', 'JavaScript', 'Which of these is NOT a JavaScript primitive type?', 'mcq', 'beginner',
 '[{"key":"A","text":"string"},{"key":"B","text":"number"},{"key":"C","text":"object"},{"key":"D","text":"boolean"}]',
 'C', 'JavaScript primitives include string, number, bigint, boolean, undefined, symbol and null. Objects are reference values, not primitives.', NULL, NULL, NULL, 0, 1, datetime('now'), datetime('now')),

-- Aptitude
('q-apt-1', 'aptitude', 'Ratios', 'Two numbers are in the ratio 3:5. If their sum is 64, what is the smaller number?', 'mcq', 'beginner',
 '[{"key":"A","text":"24"},{"key":"B","text":"32"},{"key":"C","text":"40"},{"key":"D","text":"18"}]',
 'A', 'Parts = 3 + 5 = 8. One part = 64 / 8 = 8. The smaller number is 3 * 8 = 24.', NULL, NULL, NULL, 0, 1, datetime('now'), datetime('now')),

('q-apt-2', 'aptitude', 'Percentages', 'What is 25 percent of 480?', 'mcq', 'beginner',
 '[{"key":"A","text":"96"},{"key":"B","text":"120"},{"key":"C","text":"140"},{"key":"D","text":"108"}]',
 'B', '25 percent is one quarter. 480 / 4 = 120.', NULL, NULL, NULL, 0, 1, datetime('now'), datetime('now')),

('q-apt-3', 'aptitude', 'Time and work', 'A can finish a task in 12 days and B can finish it in 18 days. Working together, how long will they take?', 'mcq', 'intermediate',
 '[{"key":"A","text":"6 days"},{"key":"B","text":"7.2 days"},{"key":"C","text":"8 days"},{"key":"D","text":"9 days"}]',
 'B', 'Combined rate = 1/12 + 1/18 = 3/36 + 2/36 = 5/36 per day. Time = 36/5 = 7.2 days.', NULL, NULL, NULL, 0, 1, datetime('now'), datetime('now')),

('q-apt-4', 'aptitude', 'Speed and distance', 'A car travels 120 km in 2 hours. At the same speed, how far will it travel in 90 minutes?', 'mcq', 'beginner',
 '[{"key":"A","text":"80 km"},{"key":"B","text":"90 km"},{"key":"C","text":"100 km"},{"key":"D","text":"60 km"}]',
 'B', 'Speed = 120 / 2 = 60 km/h. In 1.5 hours it covers 60 * 1.5 = 90 km.', NULL, NULL, NULL, 0, 1, datetime('now'), datetime('now')),

('q-apt-5', 'aptitude', 'Probability', 'Two fair dice are rolled. What is the probability that the sum is 7?', 'mcq', 'intermediate',
 '[{"key":"A","text":"1/12"},{"key":"B","text":"1/9"},{"key":"C","text":"1/6"},{"key":"D","text":"5/36"}]',
 'C', 'There are 36 equally likely outcomes. The six outcomes that sum to 7 are (1,6), (2,5), (3,4), (4,3), (5,2) and (6,1). Probability = 6/36 = 1/6.', NULL, NULL, NULL, 0, 1, datetime('now'), datetime('now')),

('q-apt-6', 'aptitude', 'Number series', 'Find the next number: 2, 6, 12, 20, 30, ?', 'mcq', 'beginner',
 '[{"key":"A","text":"36"},{"key":"B","text":"40"},{"key":"C","text":"42"},{"key":"D","text":"44"}]',
 'C', 'The pattern is n(n+1): 1*2, 2*3, 3*4, 4*5, 5*6, so the next term is 6*7 = 42.', NULL, NULL, NULL, 0, 1, datetime('now'), datetime('now')),

('q-apt-7', 'aptitude', 'Averages', 'The average of five numbers is 20. If one number, 15, is removed, what is the average of the remaining four numbers?', 'mcq', 'intermediate',
 '[{"key":"A","text":"20"},{"key":"B","text":"21.25"},{"key":"C","text":"22"},{"key":"D","text":"18.75"}]',
 'B', 'Total of five numbers = 5 * 20 = 100. After removing 15 the total is 85. New average = 85 / 4 = 21.25.', NULL, NULL, NULL, 1, 1, datetime('now'), datetime('now')),

('q-apt-8', 'aptitude', 'Data interpretation', 'A shop sold 400 units in January, 500 in February and 650 in March. What is the percentage increase from February to March?', 'mcq', 'intermediate',
 '[{"key":"A","text":"15 percent"},{"key":"B","text":"20 percent"},{"key":"C","text":"30 percent"},{"key":"D","text":"35 percent"}]',
 'C', 'Increase = 650 - 500 = 150. Percentage increase = 150 / 500 * 100 = 30 percent.', NULL, NULL, NULL, 0, 1, datetime('now'), datetime('now')),

('q-apt-9', 'aptitude', 'Simple interest', 'What is the simple interest on 5000 rupees at 8 percent per year for 2 years?', 'mcq', 'beginner',
 '[{"key":"A","text":"400 rupees"},{"key":"B","text":"800 rupees"},{"key":"C","text":"1000 rupees"},{"key":"D","text":"500 rupees"}]',
 'B', 'Simple interest = P * R * T / 100 = 5000 * 8 * 2 / 100 = 800 rupees.', NULL, NULL, NULL, 0, 1, datetime('now'), datetime('now')),

('q-apt-10', 'aptitude', 'Time and work', 'A pipe fills a tank in 6 hours and another drains it in 9 hours. If both are open, how long will the tank take to fill?', 'mcq', 'advanced',
 '[{"key":"A","text":"15 hours"},{"key":"B","text":"18 hours"},{"key":"C","text":"12 hours"},{"key":"D","text":"10 hours"}]',
 'B', 'Net rate = 1/6 - 1/9 = 3/18 - 2/18 = 1/18 of the tank per hour, so it takes 18 hours.', NULL, NULL, NULL, 1, 1, datetime('now'), datetime('now')),

-- Coding
('q-code-1', 'coding', 'Output prediction', 'What does this Python code print? print(sum(range(4)))', 'mcq', 'beginner',
 '[{"key":"A","text":"4"},{"key":"B","text":"6"},{"key":"C","text":"10"},{"key":"D","text":"0"}]',
 'B', 'range(4) produces 0, 1, 2, 3. Their sum is 6. The stop value is excluded.', NULL, NULL, NULL, 0, 1, datetime('now'), datetime('now')),

('q-code-2', 'coding', 'Data structures', 'What is the time complexity of reversing a singly linked list in the standard iterative way?', 'mcq', 'intermediate',
 '[{"key":"A","text":"O(1)"},{"key":"B","text":"O(log n)"},{"key":"C","text":"O(n)"},{"key":"D","text":"O(n^2)"}]',
 'C', 'Each node is visited once while pointers are redirected, so the work is linear in the number of nodes.', NULL, NULL, NULL, 0, 1, datetime('now'), datetime('now')),

('q-code-3', 'coding', 'Algorithms', 'Which approach finds a pair of numbers summing to a target in an unsorted array most efficiently?', 'mcq', 'intermediate',
 '[{"key":"A","text":"Check every pair with two nested loops"},{"key":"B","text":"Sort and then use a hash set of seen values"},{"key":"C","text":"Use a hash set of seen values in one pass"},{"key":"D","text":"Convert the array to a string"}]',
 'C', 'A single pass with a hash set storing previously seen values is O(n) time and O(n) space. Nested loops are O(n^2).', NULL, NULL, NULL, 0, 1, datetime('now'), datetime('now')),

('q-code-4', 'coding', 'Strings', 'Write a function or clear pseudocode that counts the number of vowels in a string. Explain your approach and edge cases.', 'coding', 'intermediate', NULL, NULL,
 'Iterate over the characters, normalise case, and check membership in the set of vowels. Consider empty strings, y as a consonant, and non-letter characters. This is a reasoning exercise: code is not executed by Interview Arena.',
 'I would keep a set of vowels aeiou, convert the input to lowercase, and loop once through each character. If the character is in the set, I increment a counter. I would handle an empty string by returning 0 and ignore characters that are not letters. The time complexity is O(n) and the extra space is O(1).',
 '{"key_points":[{"point":"Iterates over characters","keywords":["loop","iterate","each","character","for"]},{"point":"Handles case or vowel set","keywords":["lowercase","case","set","vowel","aeiou"]},{"point":"Handles an edge case","keywords":["empty","edge","null","non-letter","return 0"]},{"point":"States complexity or approach","keywords":["O(n)","linear","complexity","counter"]}],"min_words":45}',
 NULL, 1, 1, datetime('now'), datetime('now')),

('q-code-5', 'coding', 'Pseudocode', 'What is the final value of total?

total = 0
for i from 1 to 4:
  total = total + i * 2', 'mcq', 'beginner',
 '[{"key":"A","text":"8"},{"key":"B","text":"10"},{"key":"C","text":"20"},{"key":"D","text":"16"}]',
 'C', 'The loop adds 2, 4, 6 and 8, giving 20.', NULL, NULL, NULL, 0, 1, datetime('now'), datetime('now')),

('q-code-6', 'coding', 'Searching', 'Explain how binary search works and state the condition required for it to be valid.', 'short_text', 'advanced', NULL, NULL,
 'Binary search repeatedly halves a sorted search space by comparing the middle element with the target. It requires random access and a sorted (or monotonic) range, and runs in O(log n) time.',
 'Binary search works on a sorted array. I compare the target with the middle element. If it matches, I return the index. If the target is smaller, I search the left half; otherwise the right half. Each step halves the range, so it takes O(log n) time. The input must be sorted and the midpoint calculation should avoid overflow in languages with fixed-size integers.',
 '{"key_points":[{"point":"Requires sorted input","keywords":["sorted","ordered","monotonic"]},{"point":"Compares the middle element","keywords":["middle","mid","half"]},{"point":"Halves the range each step","keywords":["half","halve","divide","discard"]},{"point":"States O(log n) complexity","keywords":["log n","logarithm","O(log"]}],"min_words":45}',
 NULL, 1, 1, datetime('now'), datetime('now')),

-- Communication
('q-comm-1', 'communication', 'Self introduction', 'Introduce yourself for a campus placement interview in under two minutes.', 'long_text', 'beginner', NULL, NULL,
 'Structure: name and course, one relevant skill or project, a concrete example, and why you are here. Keep it conversational, not memorised. Adapt any sample to your real experience.',
 'Good morning. I am a final-year BSc Computer Science student from Kochi. Over the last year I built a library management web app with a small team, where I handled the database and the issue-return flow. I enjoy breaking a problem into small steps and testing edge cases. I am here because this role would let me work on backend features and learn from a strong engineering team.',
 '{"key_points":[{"point":"Introduces name and education","keywords":["student","college","degree","bsc","bca","btech","final year","graduate"]},{"point":"Mentions a relevant project or skill","keywords":["project","built","skill","internship","database","team"]},{"point":"Gives a concrete example","keywords":["built","handled","created","team","learned","example"]},{"point":"Connects to the opportunity","keywords":["role","company","opportunity","learn","contribute"]}],"min_words":55}',
 NULL, 0, 1, datetime('now'), datetime('now')),

('q-comm-2', 'communication', 'Project explanation', 'Explain your final-year project to an interviewer who has not seen it.', 'long_text', 'intermediate', NULL, NULL,
 'Cover the problem, the users, your specific contribution, the technology, one challenge, and the outcome. Avoid unexplained jargon and do not claim features you did not build.',
 'Our project was a hostel complaint tracker for our college. Students could raise a complaint with a photo and staff could update its status, which replaced a paper register. I built the login and complaint status APIs and wrote the SQL queries for the staff dashboard. My biggest challenge was preventing duplicate complaints, which I solved with a unique check on student, category and open date. By the final demo we had tested it with 40 sample complaints from our hostel.',
 '{"key_points":[{"point":"States the problem and users","keywords":["problem","users","students","staff","hostel","college"]},{"point":"Explains your specific contribution","keywords":["i built","my role","i handled","i wrote","contributed"]},{"point":"Names the technology","keywords":["technology","stack","sql","react","python","java","php","node"]},{"point":"Mentions a challenge or outcome","keywords":["challenge","learned","tested","result","solved","demo"]}],"min_words":60}',
 NULL, 0, 1, datetime('now'), datetime('now')),

('q-comm-3', 'communication', 'Explanation', 'Explain what an API is to a non-technical person.', 'long_text', 'intermediate', NULL, NULL,
 'Use a concrete analogy, avoid unexplained acronyms, and state what the API does rather than how it is implemented. Sample answers are illustrations; use your own words.',
 'An API is a way for two programs to talk to each other without knowing how the other one works internally. Think of a restaurant. You tell the waiter what you want, the kitchen prepares it, and the waiter brings it back. The menu is the set of allowed requests. In the same way, an app can ask another service for the weather or a payment status and receive a predictable response.',
 '{"key_points":[{"point":"Uses an accessible analogy","keywords":["like","similar","restaurant","menu","waiter","think of"]},{"point":"Explains that two systems communicate","keywords":["two programs","systems","communicate","talk","request","response"]},{"point":"Avoids unexplained jargon","keywords":["without","know","internal","simple"]},{"point":"Mentions predictable requests or responses","keywords":["request","response","allow","send","receive"]}],"min_words":50}',
 NULL, 1, 1, datetime('now'), datetime('now')),

('q-comm-4', 'communication', 'Professional writing', 'Write a short professional email to your project guide requesting a two-day extension for a report.', 'long_text', 'beginner', NULL, NULL,
 'Use a clear subject line, a brief reason, a specific request, a new delivery date, and a professional sign-off. Keep it short and accountable.',
 'Subject: Request for a two-day extension on the project report

Dear Professor Rao,

I am writing to request a two-day extension for the final project report, currently due on Friday. Our testing round took longer than planned because we found an issue in the login flow. I have attached the current draft and a task list for the remaining work.

If approved, I will submit the completed report by Sunday evening. I am happy to discuss this after class.

Thank you,
Asha Menon',
 '{"key_points":[{"point":"Uses a subject line","keywords":["subject"]},{"point":"Explains the reason briefly","keywords":["because","reason","due","testing","issue"]},{"point":"States a specific request and date","keywords":["request","extension","submit","sunday","deadline","two-day"]},{"point":"Ends professionally","keywords":["thank","regards","sincerely","dear"]}],"min_words":50}',
 NULL, 0, 1, datetime('now'), datetime('now')),

('q-comm-5', 'communication', 'Group discussion', 'Group discussion prompt: Should companies use AI tools to screen job candidates? Give a balanced view in under 150 words.', 'long_text', 'advanced', NULL, NULL,
 'State a position, give one benefit, acknowledge one risk, and propose a safeguard. Do not invent statistics. In a real group discussion, invite others in and build on their points.',
 'AI screening can reduce the time spent on large application volumes and give every candidate a consistent first pass. However, these tools can learn bias from historical hiring data and can reject strong candidates for reasons that are hard to explain. I would support limited use for scheduling or structured skill checks, with human review before any rejection and transparent criteria shared with candidates. The goal should be faster shortlisting without hiding the decision from the people it affects.',
 '{"key_points":[{"point":"States a clear position","keywords":["support","believe","should","would","view"]},{"point":"Gives a benefit","keywords":["speed","consistent","time","scale","efficient"]},{"point":"Acknowledges a risk","keywords":["bias","risk","unfair","error","transparent"]},{"point":"Proposes a safeguard","keywords":["human review","transparent","audit","explain","limit"]}],"min_words":70}',
 NULL, 1, 1, datetime('now'), datetime('now')),

('q-comm-6', 'communication', 'Workplace scenario', 'A teammate repeatedly misses agreed deadlines, which is affecting your work. How would you respond?', 'long_text', 'intermediate', NULL, NULL,
 'Focus on observable behaviour and impact, speak privately first, ask what is blocking them, agree on a concrete next step, and escalate only if the pattern continues. Avoid blame and accusations.',
 'I would ask for a short private conversation and describe the specific impact, for example that a dependent task was blocked twice this week. I would ask whether the deadline or workload is realistic and whether the priority is unclear. Then we could agree on one small checkpoint and a date. If the pattern continued after that, I would raise it with the project lead using facts rather than complaints.',
 '{"key_points":[{"point":"Uses a private, respectful conversation","keywords":["private","talk","conversation","respect","ask"]},{"point":"Focuses on behaviour and impact","keywords":["impact","specific","deadline","blocked","fact"]},{"point":"Explores the cause","keywords":["ask","block","workload","priority","understand"]},{"point":"Agrees a concrete next step","keywords":["agree","checkpoint","plan","next step","escalat"]}],"min_words":50}',
 NULL, 0, 1, datetime('now'), datetime('now')),

('q-comm-7', 'communication', 'STAR framework', 'Using the STAR framework, describe a situation where you received difficult feedback.', 'long_text', 'intermediate', NULL, NULL,
 'STAR means Situation, Task, Action, Result. Be specific, take responsibility, and explain what changed afterwards. Adapt the sample to your actual experience.',
 'During my first internship, my mentor pointed out that my pull requests had large, mixed changes and were hard to review. My task was to make my work easier for the team to check. I started splitting each change into smaller commits, wrote a short description of the approach, and asked for early feedback before finishing. The next three pull requests were merged with minor comments, and I now keep that habit in college projects.',
 '{"key_points":[{"point":"Sets the situation","keywords":["during","when","project","internship","mentor"]},{"point":"Explains the task","keywords":["task","needed","goal","responsible"]},{"point":"Describes specific actions","keywords":["i started","i changed","i asked","i began"]},{"point":"States a result and lesson","keywords":["result","merged","improved","learned","now"]}],"min_words":55}',
 NULL, 1, 1, datetime('now'), datetime('now')),

-- Logical Reasoning
('q-log-1', 'logical-reasoning', 'Syllogism', 'All roses are flowers. Some flowers fade quickly. Which conclusion must be true?', 'mcq', 'beginner',
 '[{"key":"A","text":"Some roses fade quickly"},{"key":"B","text":"All flowers are roses"},{"key":"C","text":"All roses are flowers"},{"key":"D","text":"No rose fades quickly"}]',
 'C', 'The first premise states it directly. The other options are not guaranteed: the flowers that fade quickly may not be roses.', NULL, NULL, NULL, 0, 1, datetime('now'), datetime('now')),

('q-log-2', 'logical-reasoning', 'Number series', 'Find the next term: 3, 8, 15, 24, 35, ?', 'mcq', 'beginner',
 '[{"key":"A","text":"46"},{"key":"B","text":"48"},{"key":"C","text":"49"},{"key":"D","text":"44"}]',
 'B', 'The terms are n^2 - 1 for n = 2, 3, 4, 5, 6. Alternatively the differences are 5, 7, 9, 11, so the next difference is 13 and 35 + 13 = 48.', NULL, NULL, NULL, 0, 1, datetime('now'), datetime('now')),

('q-log-3', 'logical-reasoning', 'Odd one out', 'Which number does not belong: 121, 144, 169, 200?', 'mcq', 'beginner',
 '[{"key":"A","text":"121"},{"key":"B","text":"144"},{"key":"C","text":"169"},{"key":"D","text":"200"}]',
 'D', '121 is 11 squared, 144 is 12 squared and 169 is 13 squared. 200 is not a perfect square.', NULL, NULL, NULL, 0, 1, datetime('now'), datetime('now')),

('q-log-4', 'logical-reasoning', 'Coding and decoding', 'If CAT is coded as 3120 using letter positions, how is DOG coded?', 'mcq', 'intermediate',
 '[{"key":"A","text":"4157"},{"key":"B","text":"4156"},{"key":"C","text":"3157"},{"key":"D","text":"4158"}]',
 'A', 'C = 3, A = 1, T = 20, so CAT becomes 3120. D = 4, O = 15, G = 7, so DOG becomes 4157.', NULL, NULL, NULL, 0, 1, datetime('now'), datetime('now')),

('q-log-5', 'logical-reasoning', 'Blood relations', 'Pointing to a photo, Ravi says: She is the daughter of my mother only son. How is the girl related to Ravi?', 'mcq', 'intermediate',
 '[{"key":"A","text":"His sister"},{"key":"B","text":"His daughter"},{"key":"C","text":"His niece"},{"key":"D","text":"His cousin"}]',
 'B', 'Ravi mother has only one son, who is Ravi himself. The daughter of that person is Ravi daughter.', NULL, NULL, NULL, 1, 1, datetime('now'), datetime('now')),

('q-log-6', 'logical-reasoning', 'Direction sense', 'A person walks 5 km north, turns right and walks 3 km, then turns right and walks 5 km. Where is the person relative to the start?', 'mcq', 'intermediate',
 '[{"key":"A","text":"3 km east"},{"key":"B","text":"3 km west"},{"key":"C","text":"5 km north"},{"key":"D","text":"At the start"}]',
 'A', 'The two 5 km moves are north and south, cancelling out. The remaining displacement is 3 km east.', NULL, NULL, NULL, 0, 1, datetime('now'), datetime('now')),

-- SQL and Databases
('q-sql-1', 'sql-databases', 'Subqueries', 'Which query returns the second highest salary from an employees table with a salary column?', 'mcq', 'intermediate',
 '[{"key":"A","text":"SELECT MAX(salary) FROM employees"},{"key":"B","text":"SELECT MAX(salary) FROM employees WHERE salary < (SELECT MAX(salary) FROM employees)"},{"key":"C","text":"SELECT salary FROM employees ORDER BY salary"},{"key":"D","text":"SELECT MIN(salary) FROM employees"}]',
 'B', 'The inner query finds the highest salary. Excluding it and taking the maximum of the rest gives the second highest distinct salary. Ties are handled as a single salary value.', NULL, NULL, NULL, 0, 1, datetime('now'), datetime('now')),

('q-sql-2', 'sql-databases', 'Aggregation', 'How does COUNT(column) differ from COUNT(*) in SQL?', 'mcq', 'intermediate',
 '[{"key":"A","text":"COUNT(column) ignores NULL values in that column"},{"key":"B","text":"COUNT(*) counts only one row"},{"key":"C","text":"They always return the same value"},{"key":"D","text":"COUNT(column) counts distinct values by default"}]',
 'A', 'COUNT(*) counts rows. COUNT(column) counts non-NULL values in that column, so the results can differ when NULLs are present.', NULL, NULL, NULL, 0, 1, datetime('now'), datetime('now')),

('q-sql-3', 'sql-databases', 'Keys', 'What is the main purpose of a foreign key?', 'mcq', 'beginner',
 '[{"key":"A","text":"To encrypt the referenced column"},{"key":"B","text":"To enforce that a value references an existing row"},{"key":"C","text":"To create a backup of the table"},{"key":"D","text":"To sort rows automatically"}]',
 'B', 'A foreign key creates a referential integrity constraint: a value must match a key in the referenced table, or be NULL where allowed.', NULL, NULL, NULL, 0, 1, datetime('now'), datetime('now')),

('q-sql-4', 'sql-databases', 'Joins', 'What does an INNER JOIN return?', 'mcq', 'intermediate',
 '[{"key":"A","text":"All rows from both tables, with NULLs where there is no match"},{"key":"B","text":"Only rows with matching values in both tables"},{"key":"C","text":"Only rows from the left table"},{"key":"D","text":"Every possible combination of rows"}]',
 'B', 'INNER JOIN keeps only combinations where the join condition matches. LEFT JOIN keeps unmatched left rows with NULLs.', NULL, NULL, NULL, 1, 1, datetime('now'), datetime('now')),

('q-sql-5', 'sql-databases', 'Indexes', 'Which statement about database indexes is most accurate?', 'mcq', 'advanced',
 '[{"key":"A","text":"Indexes speed up all queries and have no cost"},{"key":"B","text":"Indexes can speed up reads but add write and storage cost"},{"key":"C","text":"Indexes guarantee unique values"},{"key":"D","text":"Indexes remove the need for WHERE clauses"}]',
 'B', 'An index is an extra data structure. It can make lookups and joins faster, but every insert, update or delete must maintain it, and it uses storage. Unique indexes are a separate constraint.', NULL, NULL, NULL, 1, 1, datetime('now'), datetime('now')),

('q-sql-6', 'sql-databases', 'Normalization', 'Explain why normalization is useful and give one trade-off.', 'short_text', 'advanced', NULL, NULL,
 'Normalization reduces duplication and update anomalies by organising data into related tables. The trade-off is that reads may require more joins, which can affect performance or query complexity.',
 'Normalization removes repeated data by splitting it into related tables, so a change is made in one place instead of many. That reduces inconsistency, for example if an address changes. The trade-off is that reading a complete record may need several joins, which adds query complexity and can be slower. Denormalization is sometimes used for reporting or read-heavy screens.',
 '{"key_points":[{"point":"Reduces duplication or anomalies","keywords":["duplicat","redundan","anomal","repeat"]},{"point":"Explains a consistency benefit","keywords":["consisten","single","one place","update"]},{"point":"Names the join or performance trade-off","keywords":["join","performance","slower","complex","trade"]}],"min_words":40}',
 NULL, 1, 1, datetime('now'), datetime('now')),

-- CS Fundamentals
('q-cs-1', 'cs-fundamentals', 'Algorithms', 'What is the time complexity of binary search on a sorted array?', 'mcq', 'beginner',
 '[{"key":"A","text":"O(n)"},{"key":"B","text":"O(log n)"},{"key":"C","text":"O(n log n)"},{"key":"D","text":"O(1)"}]',
 'B', 'Binary search halves the search range at every step, so the number of steps is logarithmic in the input size.', NULL, NULL, NULL, 0, 1, datetime('now'), datetime('now')),

('q-cs-2', 'cs-fundamentals', 'Data structures', 'Which data structure is used by breadth-first search to track nodes to visit?', 'mcq', 'beginner',
 '[{"key":"A","text":"Stack"},{"key":"B","text":"Queue"},{"key":"C","text":"Hash table"},{"key":"D","text":"Binary heap"}]',
 'B', 'BFS uses a FIFO queue so nodes are visited level by level. DFS uses a stack or recursion.', NULL, NULL, NULL, 0, 1, datetime('now'), datetime('now')),

('q-cs-3', 'cs-fundamentals', 'Web', 'What is the difference between HTTP 401 and HTTP 403?', 'mcq', 'intermediate',
 '[{"key":"A","text":"401 means missing or invalid authentication; 403 means authenticated but not allowed"},{"key":"B","text":"Both mean the server is down"},{"key":"C","text":"403 means missing authentication; 401 means forbidden"},{"key":"D","text":"401 is for GET and 403 is for POST"}]',
 'A', '401 Unauthorized indicates that authentication is missing or invalid. 403 Forbidden indicates the request was understood but the authenticated user lacks permission.', NULL, NULL, NULL, 0, 1, datetime('now'), datetime('now')),

('q-cs-4', 'cs-fundamentals', 'OOP', 'What does polymorphism allow in object-oriented programming?', 'mcq', 'beginner',
 '[{"key":"A","text":"The same interface to be used for different underlying implementations"},{"key":"B","text":"A class to have no methods"},{"key":"C","text":"Variables to bypass type checks"},{"key":"D","text":"Tables to share rows"}]',
 'A', 'Polymorphism lets code call a common interface while different classes provide their own behaviour, for example a Shape interface with Circle and Rectangle implementations.', NULL, NULL, NULL, 0, 1, datetime('now'), datetime('now')),

('q-cs-5', 'cs-fundamentals', 'Hardware', 'Why is RAM described as volatile memory?', 'mcq', 'beginner',
 '[{"key":"A","text":"It loses its contents when power is removed"},{"key":"B","text":"It can only be read once"},{"key":"C","text":"It stores data permanently"},{"key":"D","text":"It is slower than a hard disk"}]',
 'A', 'Volatile memory needs power to retain data. RAM is used for active programs and data, while storage such as an SSD keeps data without power.', NULL, NULL, NULL, 0, 1, datetime('now'), datetime('now')),

('q-cs-6', 'cs-fundamentals', 'Transactions', 'Explain the ACID properties of a database transaction in simple terms.', 'short_text', 'advanced', NULL, NULL,
 'Atomicity: all or nothing. Consistency: valid state to valid state. Isolation: concurrent transactions do not interfere improperly. Durability: committed changes survive failure.',
 'Atomicity means a transaction happens fully or not at all. Consistency means the database moves from one valid state to another while respecting constraints. Isolation means concurrent transactions do not see each other incomplete work. Durability means once a transaction is committed, it survives a crash. Together they make transactional systems predictable.',
 '{"key_points":[{"point":"Explains atomicity","keywords":["atomic","all or nothing","fully","rollback"]},{"point":"Explains consistency","keywords":["consisten","constraint","valid state"]},{"point":"Explains isolation","keywords":["isolat","concurrent","interfere"]},{"point":"Explains durability","keywords":["durabl","crash","survive","persist"]}],"min_words":45}',
 NULL, 1, 1, datetime('now'), datetime('now')),

-- Resume-based
('q-res-1', 'resume-based', 'Resume walkthrough', 'Walk me through your resume.', 'long_text', 'beginner', NULL, NULL,
 'Give a short narrative rather than reading every line: education, the experiences most relevant to the role, one project with an outcome, and how it connects to this job. Be ready to go deeper on any line.',
 'I am completing my BCom degree at a college in Jaipur, where I focused on accounting and business analytics. I interned for two months at a small firm, where I cleaned sales data in spreadsheets and prepared a weekly summary for the owner. I also built a simple expense tracker as a personal project. That experience showed me that I enjoy turning messy data into a clear report, which is why I am applying for this analyst role.',
 '{"key_points":[{"point":"Covers education briefly","keywords":["degree","college","student","bcom","bba","bca","btech"]},{"point":"Highlights relevant experience","keywords":["internship","work","experience","volunteer","project"]},{"point":"Gives a project outcome","keywords":["built","created","improved","report","result"]},{"point":"Connects to the role","keywords":["role","analyst","developer","position","apply"]}],"min_words":55}',
 NULL, 0, 1, datetime('now'), datetime('now')),

('q-res-2', 'resume-based', 'Project ownership', 'You listed a group project on your resume. What was your specific contribution?', 'short_text', 'intermediate', NULL, NULL,
 'Be precise about your own work, name the parts you personally built or tested, and be ready to explain technical decisions. Do not claim the whole project if the work was shared.',
 'I was responsible for the authentication flow and the MySQL schema. I implemented signup and login, added password hashing, and wrote the queries for the dashboard. I also wrote the test checklist and fixed two bugs found during the demo. My teammate handled the frontend components and another teammate prepared the report.',
 '{"key_points":[{"point":"Names specific owned work","keywords":["i was responsible","i built","i implemented","my part","i wrote"]},{"point":"Mentions technology or decisions","keywords":["sql","database","auth","frontend","api","design"]},{"point":"Acknowledges shared work","keywords":["teammate","team","shared","group"]}],"min_words":45}',
 NULL, 0, 1, datetime('now'), datetime('now')),

('q-res-3', 'resume-based', 'No internship', 'Your resume does not show an internship. How would you answer an interviewer who asks about it?', 'scenario', 'intermediate', NULL, NULL,
 'Be honest and redirect to evidence of initiative: projects, coursework, competitions, volunteering or self-study. Avoid inventing experience. Explain what you learned and how it applies to the role.',
 'I did not do a formal internship, and I want to be straightforward about that. I used the time to build two projects: a quiz app and a small inventory tool, and I completed a free SQL course with practice exercises. Those projects taught me debugging, version control and how to test edge cases. I know I would still need onboarding, but I can point to work I finished independently and I learn quickly from feedback.',
 '{"key_points":[{"point":"Is honest about the gap","keywords":["did not","no internship","honest","straightforward"]},{"point":"Offers concrete alternative evidence","keywords":["project","course","volunteer","competition","self"]},{"point":"Explains learning or relevance","keywords":["learned","skill","apply","practice","experience"]}],"min_words":50}',
 NULL, 1, 1, datetime('now'), datetime('now')),

('q-res-4', 'resume-based', 'Academics', 'How would you explain a low grade or an academic gap if asked in an interview?', 'scenario', 'advanced', NULL, NULL,
 'Keep it factual and brief, take responsibility where appropriate, and emphasise what changed. Do not blame others or over-explain. Never fabricate a reason.',
 'I had a difficult second year because I was managing a family situation alongside college, and my grades in two subjects dropped. I spoke to my teachers, repeated the assessments, and changed my study routine to weekly revision instead of last-minute preparation. My grades improved in the following semesters. I am happy to discuss what I learned about planning, but I would rather focus on the work I can do now.',
 '{"key_points":[{"point":"Stays brief and factual","keywords":["because","during","situation","grade","year"]},{"point":"Takes responsibility or shows action","keywords":["i spoke","i changed","i repeated","responsib","improved"]},{"point":"Shows improvement","keywords":["improved","following","later","result"]},{"point":"Avoids blame or oversharing","keywords":["focus","learned","now","rather"]}],"min_words":50}',
 NULL, 1, 1, datetime('now'), datetime('now'));

INSERT OR IGNORE INTO achievements (id, slug, name, description, icon_key, requirement_config, xp_reward, sort_order, is_active) VALUES
  ('ach-first-victory', 'first-victory', 'First Victory', 'Complete your first practice session.', 'flag', '{"metric":"sessions","count":1}', 30, 1, 1),
  ('ach-ten-questions', 'ten-questions', 'Getting Started', 'Answer 10 questions in practice sessions.', 'check', '{"metric":"attempts","count":10}', 40, 2, 1),
  ('ach-accuracy-master', 'accuracy-master', 'Accuracy Master', 'Reach 80 percent accuracy over at least 20 attempts.', 'target', '{"metric":"accuracy","count":80,"min_attempts":20}', 100, 3, 1),
  ('ach-seven-day-streak', 'seven-day-streak', 'Seven-Day Streak', 'Practise on seven consecutive days.', 'flame', '{"metric":"streak","count":7}', 75, 4, 1),
  ('ach-coding-rookie', 'coding-rookie', 'Coding Rookie', 'Answer your first coding exercise.', 'terminal', '{"metric":"category_attempts","category":"coding","count":1}', 30, 5, 1),
  ('ach-hr-ready', 'hr-ready', 'HR Ready', 'Answer 10 HR interview questions.', 'users', '{"metric":"category_attempts","category":"hr-interview","count":10}', 60, 6, 1),
  ('ach-consistency-champion', 'consistency-champion', 'Consistency Champion', 'Complete 25 practice sessions.', 'calendar', '{"metric":"sessions","count":25}', 120, 7, 1),
  ('ach-hundred-questions', 'hundred-questions', 'Century', 'Answer 100 questions.', 'award', '{"metric":"attempts","count":100}', 150, 8, 1),
  ('ach-mock-ready', 'mock-ready', 'Mock Interview Ready', 'Complete your first mock interview.', 'mic', '{"metric":"mock_sessions","count":1}', 50, 9, 1),
  ('ach-level-five', 'level-five', 'Rising Star', 'Reach level 5.', 'star', '{"metric":"level","count":5}', 100, 10, 1);

INSERT OR IGNORE INTO quests (id, slug, title, description, quest_type, requirement_config, xp_reward, sort_order, is_active) VALUES
  ('quest-apt-5', 'answer-five-aptitude', 'Numbers Warm-Up', 'Answer 5 aptitude questions today.', 'daily', '{"metric":"attempts","count":5,"category":"aptitude"}', 25, 1, 1),
  ('quest-hr-session', 'one-hr-session', 'Speak Like a Pro', 'Complete 1 HR practice session today.', 'daily', '{"metric":"sessions","count":1,"category":"hr-interview"}', 25, 2, 1),
  ('quest-code-2', 'two-coding', 'Code Thinker', 'Answer 2 coding exercises today.', 'daily', '{"metric":"category_attempts","count":2,"category":"coding"}', 30, 3, 1),
  ('quest-15-min', 'fifteen-minutes', 'Focused Fifteen', 'Practise for 15 minutes today.', 'daily', '{"metric":"minutes","count":15}', 25, 4, 1),
  ('quest-weakest', 'weakest-category', 'Close the Gap', 'Complete 1 session in your weakest category.', 'daily', '{"metric":"weakest_sessions","count":1}', 30, 5, 1),
  ('quest-10-q', 'ten-questions', 'Double Digits', 'Answer 10 questions today.', 'daily', '{"metric":"attempts","count":10}', 30, 6, 1),
  ('quest-tech-3', 'three-technical', 'Technical Trio', 'Answer 3 technical questions today.', 'daily', '{"metric":"correct","count":3,"category":"technical-interview"}', 25, 7, 1),
  ('quest-week-sessions', 'weekly-five-sessions', 'Weekly Grind', 'Complete 5 practice sessions this week.', 'weekly', '{"metric":"sessions","count":5}', 100, 1, 1),
  ('quest-week-questions', 'weekly-twenty', 'Twenty Question Sprint', 'Answer 20 questions this week.', 'weekly', '{"metric":"attempts","count":20}', 100, 2, 1),
  ('quest-week-mock', 'weekly-mock', 'Mock Week', 'Complete 1 mock interview this week.', 'weekly', '{"metric":"mock_sessions","count":1}', 100, 3, 1);

INSERT OR IGNORE INTO announcements (id, title, body, is_published, published_at, created_by, created_at) VALUES
  ('ann-welcome', 'Welcome to Interview Arena', 'Practise a little every day, claim your daily quests, and watch your readiness indicator grow. Automated feedback is a study aid, not a guarantee of interview success.', 1, datetime('now'), NULL, datetime('now'));
