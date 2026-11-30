"""Writes heavy-backup.json: 3 years of synthetic data (25k records, 30 habits with ~23k entries, 4k tasks).

Restore it into the .bench app only (Settings > Backup & data > Restore from backup), never the real app.
See bench.sh in this folder.
"""
import json, random, time
random.seed(7)
now = int(time.time()*1000); DAY = 86400000; today = now//DAY
cats = [dict(id=i+1, name=n, emoji="food", color=i%11, type=t, sortOrder=i) for i,(n,t) in enumerate(
  [("Food",0),("Transport",0),("Shopping",0),("Bills",0),("Rent",0),("Health",0),("Education",0),("Fun",0),("Family",0),("Other",0),
   ("Salary",1),("Freelance",1),("Gift",1),("Other income",1)])]
wallets = [dict(id=i+1, name=n, initialMinor=5_000_000, sortOrder=i) for i,n in enumerate(["Cash","bKash","Bank","Card","Savings"])]
words = "tea lunch rickshaw bus groceries rice fish internet phone book movie medicine coffee snacks uber fuel gift rent bill".split()
txns = []
for i in range(25000):
    t = 0 if random.random() < .88 else (1 if random.random() < .7 else 2)
    w = random.randint(1,5)
    d = dict(id=i+1, type=t, amountMinor=random.randint(20,5000)*100, walletId=w,
             title=" ".join(random.sample(words,2)), tags=random.choice(["","food","work,trip"]),
             epochMillis=now - random.randint(0, 3*365)*DAY - random.randint(0,DAY))
    if t == 2: d["toWalletId"] = w % 5 + 1
    else: d["categoryId"] = random.randint(1,10) if t == 0 else random.randint(11,14)
    txns.append(d)
goals = [dict(id=i+1, title=f"Goal {i+1}", sortOrder=i) for i in range(5)]
habits = [dict(id=i+1, goalId=i%5+1, name=f"Habit {i+1}", color=i%11, position=i,
               kind=1 if i%4==0 else 0, targetValue=8.0 if i%4==0 else 0.0, unit="glasses" if i%4==0 else "") for i in range(30)]
entries = []
for h in habits:
    for d in range(today-3*365, today+1):
        if random.random() < .7:
            entries.append(dict(habitId=h["id"], epochDay=d, value=random.randint(1,10)*1000 if h["kind"] else 2, at=d*DAY+30000000))
lists = [dict(id=i+1, name=n, sortOrder=i) for i,n in enumerate(["Personal","Work","Home","Study","Errands","Side project"])]
tasks = []
for i in range(4000):
    done = random.random() < .7
    tasks.append(dict(id=i+1, title=f"Task {i+1} " + " ".join(random.sample(words,3)), listId=random.randint(1,6),
        priority=random.randint(1,4), dueEpochDay=today + random.randint(-60,60) if random.random()<.6 else None,
        completedAt=now - random.randint(0,700)*DAY if done else None, position=i, createdAt=now - random.randint(0,900)*DAY,
        tags=random.choice(["","home","work,urgent"])))
budgets = [dict(id=i+1, name=f"Budget {c['name']}", targetMinor=2_000_000, startEpochDay=today-400, categoryIds=str(c["id"])) for i,c in enumerate(cats[:8])]
b = dict(createdAt=now, wallets=wallets, categories=cats, txns=txns, recurring=[], budgets=budgets, goals=goals,
         habits=habits, entries=entries, lists=lists, tasks=tasks)
json.dump(b, open("heavy-backup.json","w"))
print(len(txns), len(entries), len(tasks))
