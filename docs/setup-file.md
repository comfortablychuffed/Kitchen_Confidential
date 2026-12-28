# Setup files

A setup file is a list of what's in the kitchen, as a CSV (a plain table). Open one in the app under **More, Use a setup file**, or share it to the app. Everything can be looked over and fixed before it's added, and what's in the kitchen already is left out.

**More, Save the kitchen as a list** writes the same format.

## Getting one made from a video or photos

1. Go along the shelves slowly, one shelf at a time, with labels facing the camera where you can. Open the fridge, the freezer and the spice drawer too.
2. Send the video or photos to an AI app with [this text](../core/src/main/resources/kc/prompt-food.txt). In the app it's under **More, AI prompts**, ready to copy. It works for receipts, screenshots of an order and typed lists too.
3. Save the file on the phone and open it in Kitchen Confidential. If the AI app answers with text instead of a file, copy it and tap **Paste the answer**.

## The columns

Only `name` is needed. The order doesn't matter, and columns the app doesn't know are skipped.

| Column | Means | Examples | When it's empty |
| --- | --- | --- | --- |
| `name` | What it is | `Swanson Chicken Broth` | The line is skipped |
| `counts_as` | The plain food recipes use | `chicken broth` | Worked out from the name, or asked |
| `size` | One full package | `32 oz`, `1.5 lb`, `18 count`, `2 L` | The usual size |
| `count` | How many | `3` | 1 |
| `left` | How full | `half`, `3/4`, `60%`, `almost empty` | Full |
| `place` | Where it's kept | `pantry`, `fridge`, `freezer` | Where that food usually goes |
| `spot` | Where in there | `spice cabinet`, `fridge door` | Where that food was last kept. A new name makes a new location. |
| `expires` | Best by | `2027-03-14`, `3/14/27`, `Mar 2027`, `2 weeks` | The usual time for that food |
| `opened` | Opened already | `yes` | No |
| `note` | Anything | `unsure: label turned away` | |
| `barcode` | The numbers under the bars | `051000012517` | |
| `price`, `store` | What it cost, and where | `2.49`, `Safeway` | |

```csv
name,counts_as,size,count,left,place,spot,expires,opened,note
Swanson Chicken Broth,chicken broth,32 oz,3,,pantry,,,,
Whole milk,milk,1 gal,1,half,fridge,fridge door,2027-01-08,yes,
Elk burger,ground venison,1 lb,8,,freezer,,,,
Paprika,paprika,2 oz,1,3/4,pantry,spice cabinet,,,
```
