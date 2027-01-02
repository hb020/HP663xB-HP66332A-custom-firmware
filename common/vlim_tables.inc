; Sorted groups, preserving the stock default child (LEV). Short spelling,
; NUL, long suffix, NUL. Numeric setters use the stock voltage units/parser
; without the MIN/MAX keyword table. Queries use VOLT?'s result formatter.
vl_volt_group:
        .word   33,4,1, VOLT_ALC,VOLT_LEV,vl_lim_desc,VOLT_PROT
vl_lim_desc:
        .word   vl_lim_name,vl_lim_group,0,0,0,0,0,0,0,0,-1
vl_lim_group:
        .word   82,2,-1, vl_high_desc,vl_low_desc
vl_high_desc:
        .word   vl_high_name,0,vl_scpi_hi,vl_args,3,vl_scpi_hi_q,0,0,VOLT_RESULT,2,-1
vl_low_desc:
        .word   vl_low_name,0,vl_scpi_lo,vl_args,3,vl_scpi_lo_q,0,0,VOLT_RESULT,2,-1
vl_args:
        .word   0,vl_number
vl_number:
        .word   2,0,VOLT_UNITS,0,FLOAT_PARSE,0,0,0,0,0
vl_lim_name:
        .word   76,73,77,0,73,84,0
vl_high_name:
        .word   72,73,71,72,0,0
vl_low_name:
        .word   76,79,87,0,0
vl_message:
        .word   83,101,116,116,105,110,103,115,32,99,111,110,102,108,105,99,116,0
