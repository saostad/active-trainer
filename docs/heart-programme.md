# Heart programme

For someone recovering from heart surgery or living with a heart condition. Choosing "Heart condition or surgery" among
the limitations in a profile replaces the usual daily plan with this one. **It does not replace a doctor or a cardiac
rehabilitation team.** It has not been reviewed by one either: the rules below follow published patient guidance.

## What the app does

| Rule | In the app | Where it comes from |
| --- | --- | --- |
| Be assessed first | Nothing starts until a doctor's approval is recorded in the profile | [ACPICR], [Sussex] |
| Long warm-up and cool-down | 30 % and 25 % of the session: 6 and 5 of 20 minutes | [ACPICR] asks for about 15 and at least 10 minutes; see below |
| Moderate effort, able to talk | The coach asks whether talking is still easy | [ACPICR], [Sussex] (Borg 12 to 14) |
| Keep the legs moving between efforts | Slow side steps after each effort | [Sussex] |
| Do not hold the breath | The coach reminds of it; there are no long holds | [Sussex] |
| Avoid getting down on the floor and up again | Standing moves only, no jumps | [ACPICR] |
| Let the breastbone heal | No arm moves for 3 months after surgery, or while its month is unknown | [Sussex] (12 weeks) |
| Stop on chest pain, palpitations, dizziness or breathlessness | Asked before a session, after stopping one, and in the check-in | [ACPICR] |
| Start gently again after a break | One level down for each few days away | [Sussex] |
| Work towards 150 minutes a week | 5 days a week, 20 minutes, are suggested | [Sussex] |

The warm-up and cool-down are shorter than that guidance because home sessions are shorter than a class. Their shares
can be raised to 40 % in Settings → Heart programme, and a 30-minute session gives 9 and 7½ minutes at the usual shares.

## How it builds up

Efforts start at 30 seconds. After a session that felt too easy, or every second one in a row that felt right, they get
10 seconds longer, up to 90. After a hard or painful one they get shorter. Half a session never counts towards more.
Level 2 adds light arm moves, level 3 wall push-ups and knee lifts. Every number is in Settings → Heart programme.

A sign from the heart sets the programme back to the first level and stops it until the doctor's approval is recorded
again. The app then shows the profile's emergency number with a button to call it.

Other sessions are left out for a heart patient, except the seated hand routines and, once the breastbone had its time
and a doctor agreed, Desk & Mouse Relief.

The code is in `trainer/HeartPlan.kt` and `trainer/SuitableSessions.kt`, the rules are checked by `HeartPlanTest`.

## Sources

Read on 2026-12-26.

- [ACPICR]: Association of Chartered Physiotherapists in Cardiovascular Rehabilitation, "Exercising at Home, a guide for people with heart conditions".
- [Sussex]: University Hospitals Sussex NHS, "Cardiac rehabilitation: Exercise for heart health and wellbeing", 2026.

[ACPICR]: https://www.wchc.nhs.uk/wp-content/uploads/2021/02/ACPICRHomeExerciseleaflet.pdf
[Sussex]: https://www.uhsussex.nhs.uk/wp-content/uploads/2026/02/2706-Cardiac-rehabilitation-–-Exercise-for-heart-health-and-wellbeing-2026.pdf
