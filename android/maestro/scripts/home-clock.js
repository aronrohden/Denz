// How many milliseconds the app's clock runs ahead in the home flow, for the launch argument fakeClockOffset. A program
// cannot be started in the past, so the flow starts one on one day and goes on two days later. The first day begins at the
// next noon, so that the flow never comes near midnight. An emulator takes its time zone from the computer that runs
// Maestro.
const now = new Date()
const noon = new Date(now.getFullYear(), now.getMonth(), now.getDate(), 12)
if (noon < now) noon.setDate(noon.getDate() + 1)
const laterNoon = new Date(noon)
laterNoon.setDate(laterNoon.getDate() + 2)

output.firstDay = String(noon - now)
output.thirdDay = String(laterNoon - now)
