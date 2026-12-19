# myJobView

A job finder that runs on your own computer. It checks the job boards of about 1,000 tech companies, keeps the software jobs in the **Vancouver / BC area or remote in Canada**, and scores each one against your resume so you can see which ones are worth applying to.

Everything stays on your machine. There's no account, no sign-up, and your resume isn't uploaded anywhere.

> **Who it's for:** people looking for software jobs in the Vancouver area or remote in Canada. It works from anywhere, but outside BC most jobs it finds won't match your location.

## What it looks like

**Today**: go through new matches one at a time, with the fit score and the reasons behind it.

![Today tab](docs/screenshots/today.png)

**Explore**: every match on one map, plotted by how many of its skills you have against how many years it asks for, plus the skills holding you back.

![Explore tab](docs/screenshots/explore.png)

**Companies**: every company the app checks, and the job board it found for each one.

![Companies tab](docs/screenshots/companies.png)

## What you need

- **Java 22.** The build asks for this exact version, and an older or newer JDK won't work. On a Mac with Homebrew: `brew install openjdk@22`. Or download it from [Adoptium](https://adoptium.net/temurin/releases/?version=22).
- **Node.js 20 or newer**, which is used to build the web page. On a Mac with Homebrew: `brew install node`. Or download it from [nodejs.org](https://nodejs.org).
- **Git**, to download the code.
- About **500 MB of free disk space.** Most of that is a headless browser and a small AI model, which download automatically the first time you run the app.

It's been used on macOS. Linux should work too. On Windows, use `gradlew.bat` instead of `./gradlew`.

## Get it running

1. Download the code:

   ```bash
   git clone https://github.com/balpreet787/myJobView.git
   ```

   ```bash
   cd myJobView
   ```

2. Start the app:

   ```bash
   ./gradlew bootRun
   ```

   The first start takes a few minutes while it downloads its dependencies. It's ready when you see `Started MyJobViewApplication`. Leave that window open, because closing it stops the app.

3. Open **http://localhost:8080** in your browser.

On the very first run, the app starts finding the companies' job boards and pulling their jobs in the background. **This can take a while**, so jobs show up gradually. After that, it refreshes every 6 hours for as long as the app is running.

To stop the app, press `Ctrl+C` in the window where it's running. Your data is kept for next time.

## First things to do

1. **Upload your resume** under **Settings → Resume** (PDF). Scores are based on the skills it finds there.
2. **Fill in your profile** under **Settings → Profile**:
   - your years of experience
   - the levels you're targeting (new grad, junior, intermediate, and so on)
   - skills the resume reader missed, or ones you don't want counted
   - whether you need visa sponsorship
   - job title words you want hidden (for example "Salesforce")

   Scores update to match.

## The tabs

- **Today**: new jobs to go through one card at a time, deciding on each as you go. The arrow keys move between cards.
- **Explore**: every matching job, with search, filters and sorting. It also shows where you stand against the matches, which missing skills hold you back most, and charts.
- **Pipeline**: the jobs you're applying to, on a board from applied to interview to offer, with follow-up reminders. You can keep notes, plus the resume and cover letter you sent, for each job.
- **Companies**: every company the app knows about and whether it found a job board for it. You can add a company, fix one whose job board wasn't found, or pull its jobs again. The **✓ No layoffs** tag marks a few big companies with no confirmed layoffs, as of Dec 2026.
- **Settings**: your resume and profile, a **Data** section, and an explanation of how the score works.

Click any job to see the full posting, why it scored the way it did, and which skills it asks for that you don't have.

## Good to know

- **Your data lives in the `data/` folder**: the database, your resume and your profile. To start over, stop the app and delete that folder.
- **Port 8080 already in use?** Something else is running on it. Close that program, or change `server.port` in `src/main/resources/application.yml`.
- **Opening it from another device?** The app only accepts connections from this computer, because it has no login. To open it from your phone, set `server.address` to `0.0.0.0` in `src/main/resources/application.yml`, and only do that on a network you trust.
- **"Cannot find a Java installation… languageVersion=22"**: Java 22 isn't installed, or Gradle can't find it. Install it (see [What you need](#what-you-need)) and try again.
- **Slow computer?** In `src/main/resources/application.yml`, lower `concurrency`, or set `browser-enabled: false`. The browser setting means it finds a few fewer job boards, but the app runs lighter.
- **robots.txt:** the app reads each site's robots.txt and skips pages it asks tools not to read. Those boards show "Not read" on the Companies tab. To read one anyway, add its URL to `data/robots-exceptions.txt`, one per line.
- **How the scores work:** your resume skills are matched against each posting's skills, along with the job's level, the years of experience it asks for, and how old the posting is. **Settings → How the score works** has the details. Scores are a rough guide, not a verdict, so read the posting.
