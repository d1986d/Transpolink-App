param([string])
 = Get-Content  -Raw
 = New-Object System.Collections.Stack
 = New-Object System.Collections.Generic.List[int]
 = 1
foreach ( in .ToCharArray()) {
    if ( -eq '{') {
        .Push()
    } elseif ( -eq '}') {
        if (.Count -gt 0) {
            .Pop()
        } else {
            .Add()
        }
    }
    if ( -eq  
) { ++ }
}
Write-Host 'Unclosed openings:' .Count
if (.Count -gt 0) {
     = [Math]::Min(10, .Count)
     = [int[]].ToArray()[0..(-1)]
    Write-Host 'Sample open lines:' ( -join ', ')
}
Write-Host 'Extra closings:' ( -join ', ')
