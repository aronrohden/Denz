// How far the app's clock is moved in the progress flow, for the launch argument fakeClockOffset. The first workout is
// logged a week ago and the second today, both at noon, so that the trend has two days and neither run comes near
// midnight. An emulator takes its time zone from the computer that runs Maestro.
const now = new Date()
const today = new Date(now.getFullYear(), now.getMonth(), now.getDate(), 12)
const lastWeek = new Date(today)
lastWeek.setDate(lastWeek.getDate() - 7)

output.lastWeek = String(lastWeek - now)
output.today = String(today - now)
